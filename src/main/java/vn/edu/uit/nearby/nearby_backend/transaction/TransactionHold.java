package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * For Moderation (registers TX-W1..TX-W3, MD-W2): an open dispute holds an ACCEPTED
 * transaction, stopping the 72-hour and 7-day timers and the release of held money
 * (FR-TX-09, FR-PM-09); the decision ends the hold by resuming, cancelling or completing
 * it. A contested no-show is opened and settled here too (FR-TX-11, moderation plan D5).
 * Every call joins the caller's database transaction and is idempotent.
 */
public interface TransactionHold {

	/**
	 * Holding an already held transaction changes nothing.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code TRANSACTION_NOT_FOUND}
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException
	 * {@code TRANSACTION_NOT_ACCEPTED} when it is not ACCEPTED
	 */
	void hold(UUID transactionId, UUID moderatorOrReporterId, String reason);

	/**
	 * The party who opened the dispute withdrew it (FR-TX-09 "tiếp tục"); the history
	 * names that user. Resuming a transaction that is not held changes nothing. A
	 * moderator's decision uses {@link #settle} instead.
	 */
	void resume(UUID transactionId, UUID userId, String reason);

	/**
	 * UC-AD-06 step 7: ends the hold as the decision says. CANCEL or COMPLETE on a
	 * transaction that is no longer ACCEPTED changes nothing (the decision already took
	 * effect).
	 */
	void settle(UUID transactionId, DisputeSettlement settlement, UUID moderatorId, String reason);

	/**
	 * FR-TX-11, UC-SP-02 for type NO_SHOW: the party reported absent contests within
	 * {@code trade.noshow_contest_hours}; the appointment becomes DISPUTED and an
	 * ACCEPTED transaction is held.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code APPOINTMENT_NOT_FOUND} for an unknown appointment or one of another
	 * transaction
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * {@code ACCESS_DENIED} unless the user is the party reported absent
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException
	 * {@code INVALID_APPOINTMENT_STATE} when not NO_SHOW_REPORTED or after the window
	 */
	NoShowContest contestNoShow(UUID appointmentId, UUID userId);

	/**
	 * The NO_SHOW dispute ended. {@code noShowConfirmed} (the contest was rejected or
	 * withdrawn) confirms the no-show and publishes {@link NoShowConfirmed} (−2 by
	 * Reputation); otherwise the appointment stays DISPUTED and nobody is penalised.
	 * Settling twice changes nothing.
	 */
	void settleNoShow(UUID appointmentId, boolean noShowConfirmed);

	/**
	 * @param reporterId the party who reported the no-show; the dispute is against them
	 * @param contestDeadlineAt the end of the contest window (the dispute window)
	 */
	record NoShowContest(UUID appointmentId, UUID transactionId, UUID reporterId, Instant contestDeadlineAt) {

	}

}
