package vn.edu.uit.nearby.nearby_backend.identity;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

/**
 * The reputation a profile shows (FR-ID-12, FR-ID-13).
 *
 * @param score R with one decimal (appendix D)
 * @param tier NEW, CAUTION, STANDARD, TRUSTED or HIGHLY_TRUSTED (FR-RP-08)
 * @param reviewCount PUBLISHED reviews about the user
 * @param completedCount COMPLETED transactions as buyer or seller
 * @param responseRate first messages answered within 24 h over 30 days, 0..1 (FR-ID-12);
 * null without data; shown to the owner only (FR-ID-13 does not list it)
 */
public record ReputationSummary(BigDecimal score, String tier, long reviewCount, long completedCount,
		@Nullable BigDecimal responseRate) {

	static ReputationSummary baseline() {
		return new ReputationSummary(new BigDecimal("50.0"), "NEW", 0, 0, null);
	}

}
