package vn.edu.uit.nearby.nearby_backend.identity;

import java.util.UUID;

/**
 * Implemented by the reputation module, so profiles show the trust panel (A31, FR-ID-12)
 * and the public reputation (A11, FR-ID-13) without identity depending on reputation
 * (register ID-W2). Without an implementation profiles show {@link #BASELINE}.
 */
public interface ProfileReputation {

	/**
	 * FR-RP-01: 50 / NEW, no review, no completed trade.
	 */
	ReputationSummary BASELINE = ReputationSummary.baseline();

	ReputationSummary reputationOf(UUID userId);

}
