package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The states of SRS table {@code tab:sm-payment} for both methods. QR_ISSUED, PENDING and
 * SUCCEEDED_HELD are live: at most one live payment exists per transaction. The only edge
 * the table leaves to Finance, out of REFUND_FAILED, is the refund retry of W08
 * (FR-AD-09).
 */
public enum PaymentStatus {

	QR_ISSUED, CONFIRMED_BY_SELLER, VOIDED, PENDING, SUCCEEDED_HELD, FAILED, EXPIRED, RELEASED, REFUND_PENDING,
	REFUNDED, REFUND_FAILED;

	private static final Map<PaymentStatus, Set<PaymentStatus>> NEXT = Map.of(QR_ISSUED,
			EnumSet.of(CONFIRMED_BY_SELLER, VOIDED), PENDING, EnumSet.of(SUCCEEDED_HELD, FAILED, EXPIRED),
			SUCCEEDED_HELD, EnumSet.of(RELEASED, REFUND_PENDING), REFUND_PENDING, EnumSet.of(REFUNDED, REFUND_FAILED),
			REFUND_FAILED, EnumSet.of(REFUND_PENDING));

	private static final Set<PaymentStatus> LIVE = EnumSet.of(QR_ISSUED, PENDING, SUCCEEDED_HELD);

	public boolean canMoveTo(PaymentStatus target) {
		return NEXT.getOrDefault(this, Set.of()).contains(target);
	}

	public boolean isLive() {
		return LIVE.contains(this);
	}

	/**
	 * The platform (through the gateway) holds the buyer's money: held, or on the way
	 * back (FR-ID-16 blocks the deletion of either party).
	 */
	public boolean holdsMoney() {
		return this == SUCCEEDED_HELD || this == REFUND_PENDING || this == REFUND_FAILED;
	}

	public static Set<PaymentStatus> liveStatuses() {
		return EnumSet.copyOf(LIVE);
	}

}
