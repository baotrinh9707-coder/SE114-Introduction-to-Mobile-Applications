package vn.edu.uit.nearby.nearby_backend.reputation;

import java.time.Instant;
import java.util.UUID;

/**
 * A COMPLETED transaction opened the two-way review window ({@code tab:sr-rp} row 1, plan
 * D9). Chat sends REVIEW_INVITE to both parties (register NT-W3).
 *
 * @param closesAt the last instant a review is accepted (FR-RP-02)
 */
public record ReviewWindowOpened(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, Instant closesAt) {

}
