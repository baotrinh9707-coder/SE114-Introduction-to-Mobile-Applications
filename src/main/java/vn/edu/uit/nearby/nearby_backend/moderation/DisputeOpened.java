package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

/**
 * A party opened a dispute (UC-SP-02/03, appB); the transaction is held and its
 * reputation effects frozen while it is open (FR-MD-07).
 *
 * @param type TRANSACTION, REVIEW, NO_SHOW or PAYMENT
 */
public record DisputeOpened(UUID disputeId, String type, UUID transactionId, UUID raisedBy, UUID againstUserId,
		Instant occurredAt) {

}
