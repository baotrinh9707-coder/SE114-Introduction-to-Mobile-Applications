package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeTimings;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * The trade jobs of SRS appendix B, every 5 minutes: UC-SY-02 expiry, UC-SY-03
 * auto-complete, UC-SY-06 meeting reminder, and the no-show confirmation after the
 * contest window (FR-TX-11).
 *
 * <p>
 * Each job reads the due ids, then changes every row in its own short database
 * transaction: the row is locked, checked again and moved by the domain transition. Locks
 * are held for one row only, one failing row does not undo the others, and overlapping or
 * repeated runs change nothing twice (FR-TX-12; ShedLock waits for X-W2).
 */
@Component
public class TradeJobs {

	static final String EVERY_5_MINUTES = "0 */5 * * * *";

	static final String VIETNAM_ZONE = "Asia/Ho_Chi_Minh";

	static final int BATCH_SIZE = 100;

	private static final Logger log = LoggerFactory.getLogger(TradeJobs.class);

	private final TransactionRepository transactions;

	private final AppointmentRepository appointments;

	private final TransactionTransitions transitions;

	private final TransactionEffects effects;

	private final TradeEvents events;

	private final TransactionTemplate perRow;

	private final TradeParameters parameters;

	private final Clock clock;

	TradeJobs(TransactionRepository transactions, AppointmentRepository appointments,
			TransactionTransitions transitions, TransactionEffects effects, TradeEvents events,
			PlatformTransactionManager transactionManager, TradeParameters parameters, Clock clock) {
		this.parameters = parameters;
		this.clock = clock;
		this.transactions = transactions;
		this.appointments = appointments;
		this.transitions = transitions;
		this.effects = effects;
		this.events = events;
		this.perRow = new TransactionTemplate(transactionManager);
		this.perRow.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	@Scheduled(cron = EVERY_5_MINUTES, zone = VIETNAM_ZONE)
	@SchedulerLock(name = "transaction.TradeJobs.runAll")
	public void runAll() {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
		expireAt(now);
		autoCompleteAt(now);
		remindAt(now);
		confirmNoShowsAt(now);
	}

	/**
	 * UC-SY-02: OFFERED past 48 hours become EXPIRED; ACCEPTED past 7 days without a
	 * confirmation become EXPIRED, or CANCELLED when the buyer's money is held.
	 * @return how many transactions changed
	 */
	public int expireAt(Instant now) {
		return forEachDue(batch -> transactions.findIdsDueForExpiry(now, batch), id -> expireOne(id, now));
	}

	/**
	 * UC-SY-03: one confirmation and 72 hours without a dispute complete the transaction.
	 */
	public int autoCompleteAt(Instant now) {
		return forEachDue(batch -> transactions.findIdsDueForAutoComplete(now, batch), id -> autoCompleteOne(id, now));
	}

	/**
	 * UC-SY-06: one reminder per CONFIRMED meeting, {@code appointment.reminder_minutes}
	 * before it.
	 */
	public int remindAt(Instant now) {
		TradeTimings timings = parameters.timings();
		return forEachDue(batch -> appointments.findIdsReminderDue(now, now.plus(timings.reminderLead()), batch),
				id -> remindOne(id, now, timings));
	}

	/**
	 * FR-TX-11: a no-show report nobody contested within
	 * {@code trade.noshow_contest_hours} is confirmed.
	 */
	public int confirmNoShowsAt(Instant now) {
		return forEachDue(batch -> appointments.findIdsNoShowDue(now, batch), id -> confirmNoShowOne(id, now));
	}

	private boolean expireOne(UUID id, Instant now) {
		Transaction transaction = transitions.lock(id);
		TransactionStatus before = transaction.getStatus();
		Optional<HistoryEntry> entry = transaction.expireIfDue(now);
		if (entry.isEmpty()) {
			return false;
		}
		transitions.record(transaction, entry.get(), null);
		if (before == TransactionStatus.OFFERED) {
			events.offerExpired(transaction);
		}
		else {
			effects.ended(transaction, now);
		}
		return true;
	}

	private boolean autoCompleteOne(UUID id, Instant now) {
		Transaction transaction = transitions.lock(id);
		Optional<HistoryEntry> entry = transaction.autoCompleteIfDue(now);
		if (entry.isEmpty()) {
			return false;
		}
		transitions.record(transaction, entry.get(), null);
		effects.completed(transaction, now);
		return true;
	}

	private boolean remindOne(UUID id, Instant now, TradeTimings timings) {
		Appointment unlocked = appointments.findById(id).orElse(null);
		if (unlocked == null) {
			return false;
		}
		Transaction transaction = transitions.lock(unlocked.getTransactionId());
		Appointment appointment = appointments.findLockedById(id).orElseThrow();
		if (!appointment.markReminderSent(now, timings)) {
			return false;
		}
		events.appointmentReminderDue(appointment, transaction);
		return true;
	}

	private boolean confirmNoShowOne(UUID id, Instant now) {
		Appointment appointment = appointments.findLockedById(id).orElse(null);
		if (appointment == null || !appointment.confirmNoShowIfDue(now)) {
			return false;
		}
		events.noShowConfirmed(appointment);
		return true;
	}

	/**
	 * Works through the due rows batch by batch. A row that fails is logged and left for
	 * the next run; the loop stops when a batch changes nothing, so a row that keeps
	 * failing cannot make it spin.
	 */
	private int forEachDue(Function<Integer, List<UUID>> dueIds, Predicate<UUID> changeOne) {
		int changed = 0;
		while (true) {
			List<UUID> due = dueIds.apply(BATCH_SIZE);
			int changedInBatch = 0;
			for (UUID id : due) {
				try {
					if (Boolean.TRUE.equals(perRow.execute(status -> changeOne.test(id)))) {
						changedInBatch++;
					}
				}
				catch (RuntimeException ex) {
					log.warn("Trade job could not process {}; it is retried on the next run", id, ex);
				}
			}
			changed += changedInBatch;
			if (due.size() < BATCH_SIZE || changedInBatch == 0) {
				return changed;
			}
		}
	}

}
