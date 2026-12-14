package vn.edu.uit.nearby.nearby_backend.reputation;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * @param score R with one decimal, as shown (appendix D)
 * @param tier NEW, CAUTION, STANDARD, TRUSTED or HIGHLY_TRUSTED
 * @param publishedReviewCount PUBLISHED reviews about the user
 * @param completedTradeCount COMPLETED transactions as buyer or seller
 */
public record CurrentReputation(UUID userId, BigDecimal score, String tier, long publishedReviewCount,
		long completedTradeCount) {

}
