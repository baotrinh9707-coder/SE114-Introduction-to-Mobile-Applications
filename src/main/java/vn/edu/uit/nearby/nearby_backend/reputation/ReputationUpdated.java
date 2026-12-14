package vn.edu.uit.nearby.nearby_backend.reputation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A new reputation snapshot (FR-RP-09). Listing already received the copy through
 * {@code SellerScores} in the same transaction (reading S12); the event is for other
 * consumers.
 *
 * @param score R, scale 2
 * @param tier NEW, CAUTION, STANDARD, TRUSTED or HIGHLY_TRUSTED (FR-RP-08)
 * @param triggerType EVENT, NIGHTLY or MANUAL
 */
public record ReputationUpdated(UUID userId, BigDecimal score, String tier, String triggerType, Instant computedAt) {

}
