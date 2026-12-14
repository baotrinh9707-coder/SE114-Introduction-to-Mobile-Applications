package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.UserRegistered;
import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewHidden;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewPublished;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewWindowOpened;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Penalty;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.PenaltySource;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewWindow;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TriggerType;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.PenaltyRepository;
import vn.edu.uit.nearby.nearby_backend.shared.event.EventIds;
import vn.edu.uit.nearby.nearby_backend.transaction.LateCancellationRecorded;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-SY-01 triggers (FR-RP-01, FR-RP-09, {@code tab:sr-rp}). Each listener runs after the
 * producer's commit in its own transaction and is retried from the outbox; a second
 * delivery of the same event changes nothing, because snapshots carry the event's
 * name-based id and penalties are unique per source.
 */
@Component
class ReputationListeners {

	private final ReputationRecomputer recomputer;

	private final PenaltyRepository penalties;

	private final TransactionLookup transactions;

	private final ReputationParameters parameters;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ReputationListeners(ReputationRecomputer recomputer, PenaltyRepository penalties, TransactionLookup transactions,
			ReputationParameters parameters, ApplicationEventPublisher events, Clock clock) {
		this.recomputer = recomputer;
		this.penalties = penalties;
		this.transactions = transactions;
		this.parameters = parameters;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * FR-RP-01: one 50 / NEW snapshot, however often the event arrives.
	 */
	@ApplicationModuleListener
	void onUserRegistered(UserRegistered event) {
		recomputer.recompute(event.userId(), TriggerType.EVENT, EventIds.of("UserRegistered", event.userId()),
				clock.instant());
	}

	/**
	 * {@code tab:sr-rp} row 1 (TX-W5, D9): the review window opens and both parties are
	 * invited; the completed count changes the tier (D7).
	 */
	@ApplicationModuleListener
	void onTransactionCompleted(TransactionCompleted event) {
		Instant completedAt = transactions.find(event.transactionId())
			.map(TransactionSnapshot::completedAt)
			.orElse(event.occurredAt());
		ReviewWindow window = new ReviewWindow(completedAt, parameters.reviewTimings().window());
		events.publishEvent(new ReviewWindowOpened(event.transactionId(), event.listingId(), event.buyerId(),
				event.sellerId(), window.closesAt()));
		UUID eventId = EventIds.of("TransactionCompleted", event.transactionId());
		Instant now = clock.instant();
		recomputer.recompute(event.buyerId(), TriggerType.EVENT, eventId, now);
		recomputer.recompute(event.sellerId(), TriggerType.EVENT, eventId, now);
	}

	/**
	 * FR-TX-11 (TX-W4): −2 at once; the contest window already passed.
	 */
	@ApplicationModuleListener
	void onNoShowConfirmed(NoShowConfirmed event) {
		Instant now = clock.instant();
		recomputer.lockUser(event.reportedUserId(), now);
		if (penalties.findByKindAndSourceId(PenaltyKind.NO_SHOW, event.appointmentId()).isEmpty()) {
			penalties.save(Penalty.confirmed(new PenaltySource(event.reportedUserId(), PenaltyKind.NO_SHOW,
					event.appointmentId(), event.transactionId(), event.occurredAt()), now));
		}
		recomputer.recompute(event.reportedUserId(), TriggerType.EVENT,
				EventIds.of("NoShowConfirmed", event.appointmentId()), now);
	}

	/**
	 * FR-TX-10, BR-13 (TX-W4, D3): −2 once the dispute window passes without a dispute;
	 * {@code PenaltyActivationJob} applies it.
	 */
	@ApplicationModuleListener
	void onLateCancellationRecorded(LateCancellationRecorded event) {
		Instant now = clock.instant();
		recomputer.lockUser(event.userId(), now);
		if (penalties.findByKindAndSourceId(PenaltyKind.LATE_CANCEL, event.transactionId()).isEmpty()) {
			penalties.save(Penalty.afterDisputeWindow(new PenaltySource(event.userId(), PenaltyKind.LATE_CANCEL,
					event.transactionId(), event.transactionId(), event.occurredAt()), parameters.disputeWindow(),
					now));
		}
		recomputer.recompute(event.userId(), TriggerType.EVENT,
				EventIds.of("LateCancellationRecorded", event.transactionId()), now);
	}

	@ApplicationModuleListener
	void onReviewPublished(ReviewPublished event) {
		recomputer.recompute(event.revieweeId(), TriggerType.EVENT, EventIds.of("ReviewPublished", event.reviewId()),
				clock.instant());
	}

	/**
	 * FR-RP-11: the score without the hidden review.
	 */
	@ApplicationModuleListener
	void onReviewHidden(ReviewHidden event) {
		recomputer.recompute(event.revieweeId(), TriggerType.EVENT, EventIds.of("ReviewHidden", event.reviewId()),
				clock.instant());
	}

}
