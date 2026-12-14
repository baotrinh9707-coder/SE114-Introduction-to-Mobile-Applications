package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * The facts of the reviewed transaction copied onto the review (dictionary
 * {@code reviews}: role, {@code auto_confirmed}, {@code gps_confirmed},
 * {@code transaction_completed_at}) and the c factor fixed at submission (reading S4).
 */
public record ReviewedTrade(UUID transactionId, UUID reviewerId, UUID revieweeId, TradeSide reviewerSide,
		boolean autoConfirmed, boolean gpsConfirmed, Instant completedAt, BigDecimal cFactor) {

}
