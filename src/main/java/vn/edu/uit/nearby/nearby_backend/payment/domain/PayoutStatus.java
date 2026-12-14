package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The states of SRS table {@code tab:sm-payout}.
 */
public enum PayoutStatus {

	PENDING, PROCESSING, PAID, FAILED;

	private static final Map<PayoutStatus, Set<PayoutStatus>> NEXT = Map.of(PENDING, EnumSet.of(PROCESSING), PROCESSING,
			EnumSet.of(PAID, FAILED), FAILED, EnumSet.of(PENDING));

	public boolean canMoveTo(PayoutStatus target) {
		return NEXT.getOrDefault(this, Set.of()).contains(target);
	}

}
