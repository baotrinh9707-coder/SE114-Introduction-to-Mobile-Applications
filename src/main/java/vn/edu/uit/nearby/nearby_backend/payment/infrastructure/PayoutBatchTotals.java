package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.time.Instant;

/**
 * One payout batch aggregated from its payouts (BG-3); JPQL constructor result, so the
 * numbers are boxed as Hibernate returns them.
 */
public record PayoutBatchTotals(String batchRef, Instant batchedAt, Long payoutCount, Long totalAmount,
		Long processingCount, Long paidCount, Long failedCount) {

}
