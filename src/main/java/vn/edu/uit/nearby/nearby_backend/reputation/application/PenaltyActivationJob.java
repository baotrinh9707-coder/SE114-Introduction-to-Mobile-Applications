package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.Penalty;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TriggerType;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.PenaltyRepository;
import vn.edu.uit.nearby.nearby_backend.shared.event.EventIds;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Plan D3, every 15 minutes: a late cancellation nobody disputed within
 * {@code dispute.window_days} starts to count (FR-TX-10, BR-13) and the user is
 * recomputed. Until Moderation exists every late cancellation is applied (RP-W3).
 */
@Component
public class PenaltyActivationJob {

	private final PenaltyRepository penalties;

	private final ReputationRecomputer recomputer;

	private final RowByRow rows;

	private final Clock clock;

	PenaltyActivationJob(PenaltyRepository penalties, ReputationRecomputer recomputer, RowByRow rows, Clock clock) {
		this.penalties = penalties;
		this.recomputer = recomputer;
		this.rows = rows;
		this.clock = clock;
	}

	@Scheduled(cron = ReviewPublicationJob.EVERY_15_MINUTES, zone = ReviewPublicationJob.VIETNAM_ZONE)
	@SchedulerLock(name = "reputation.PenaltyActivationJob.run")
	@Transactional
	public void run() {
		runAt(clock.instant());
	}

	/**
	 * @return how many penalties became APPLIED
	 */
	public int runAt(Instant now) {
		return rows.forEachDue(batch -> penalties.findIdsDueForActivation(now, PageRequest.of(0, batch)),
				id -> activateOne(id, now));
	}

	private boolean activateOne(UUID id, Instant now) {
		Penalty unlocked = penalties.findById(id).orElse(null);
		if (unlocked == null) {
			return false;
		}
		recomputer.lockUser(unlocked.getUserId(), now);
		Penalty penalty = penalties.findLockedById(id).orElseThrow();
		if (!penalty.activateIfDue(now)) {
			return false;
		}
		penalties.save(penalty);
		recomputer.recompute(penalty.getUserId(), TriggerType.EVENT, EventIds.of("PenaltyApplied", penalty.getId()),
				now);
		return true;
	}

}
