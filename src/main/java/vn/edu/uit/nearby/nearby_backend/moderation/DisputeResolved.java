package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A dispute was resolved, after the Finance approval when money moved (UC-AD-06 step 7,
 * appB). Both parties are told the outcome and the reason.
 *
 * @param outcome UPHELD or REJECTED
 * @param actions the actions taken, such as REFUND or HIDE_REVIEW
 */
public record DisputeResolved(UUID disputeId, String type, UUID transactionId, UUID raisedBy, UUID againstUserId,
		String outcome, List<String> actions, String note, Instant occurredAt) {

	public DisputeResolved {
		actions = List.copyOf(actions);
	}

}
