package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * UC-SP-02/03 input on A35 (FR-MD-07 "Loại, lý do, bằng chứng"), with the parties the
 * caller resolved from the transaction or review (plan R11).
 *
 * @param againstUserId the other party; for a REVIEW dispute the review's author
 * @param reasonCode for example ITEM_NOT_AS_DESCRIBED, UNFAIR_REVIEW (dictionary)
 */
public record NewDispute(DisputeType type, Subject subject, UUID raisedBy, UUID againstUserId, String reasonCode,
		@Nullable String description) {

	/**
	 * What the dispute is about: always the transaction, plus the review (REVIEW), the
	 * appointment (NO_SHOW) and the payment holding money, if any.
	 */
	public record Subject(UUID transactionId, @Nullable UUID reviewId, @Nullable UUID appointmentId,
			@Nullable UUID paymentId) {

		public static Subject transaction(UUID transactionId, @Nullable UUID paymentId) {
			return new Subject(transactionId, null, null, paymentId);
		}

	}

}
