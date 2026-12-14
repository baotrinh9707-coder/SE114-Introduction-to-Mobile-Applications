package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The buttons A22 shows to one party: the commands {@link Transaction} would accept right
 * now. The server still checks every command; this only spares the app from repeating the
 * rules of {@code tab:sm-tx}.
 */
public final class TradeActions {

	public static final String ACCEPT = "ACCEPT";

	public static final String REJECT = "REJECT";

	public static final String WITHDRAW = "WITHDRAW";

	public static final String CONFIRM_HANDOVER = "CONFIRM_HANDOVER";

	public static final String CONFIRM_RECEIPT = "CONFIRM_RECEIPT";

	public static final String MARK_SOLD = "MARK_SOLD";

	public static final String DENY_SALE = "DENY_SALE";

	public static final String CANCEL = "CANCEL";

	public static final String PROPOSE_APPOINTMENT = "PROPOSE_APPOINTMENT";

	/**
	 * A22 "Có vấn đề với món hàng" (FR-TX-09, register TX-W1): opens a TRANSACTION or
	 * PAYMENT dispute ({@code POST /disputes}) while the transaction is ACCEPTED and not
	 * held, or within {@code dispute.window_days} after it ended (moderation plan D6).
	 */
	public static final String REPORT_PROBLEM = "REPORT_PROBLEM";

	private TradeActions() {
	}

	public static List<String> available(Transaction t, TradeRole role, Instant now, TradeTimings timings) {
		List<String> actions = new ArrayList<>();
		if (t.getStatus() == TransactionStatus.OFFERED) {
			boolean live = t.getExpiresAt() == null || now.isBefore(t.getExpiresAt());
			if (role == TradeRole.SELLER && live) {
				actions.add(ACCEPT);
				actions.add(REJECT);
			}
			if (role == TradeRole.BUYER) {
				actions.add(WITHDRAW);
			}
			return actions;
		}
		if (t.getStatus() == TransactionStatus.COMPLETED || t.getStatus() == TransactionStatus.CANCELLED) {
			Instant endedAt = t.getStatus() == TransactionStatus.COMPLETED ? t.getCompletedAt() : t.getCancelledAt();
			addIf(actions, endedAt != null && now.isBefore(endedAt.plus(timings.disputeWindow())), REPORT_PROBLEM);
			return actions;
		}
		if (t.getStatus() != TransactionStatus.ACCEPTED || t.isOnHold()) {
			return actions;
		}
		if (role == TradeRole.SELLER) {
			addIf(actions, t.getSellerConfirmedAt() == null, CONFIRM_HANDOVER);
			addIf(actions, t.getSaleMarkedAt() == null, MARK_SOLD);
		}
		else {
			addIf(actions, t.getBuyerConfirmedAt() == null, CONFIRM_RECEIPT);
			Instant markedAt = t.getSaleMarkedAt();
			addIf(actions, markedAt != null && t.getBuyerConfirmedAt() == null
					&& now.isBefore(markedAt.plus(timings.saleDenyWindow())), DENY_SALE);
		}
		addIf(actions, !t.hasConfirmation(), CANCEL);
		actions.add(PROPOSE_APPOINTMENT);
		actions.add(REPORT_PROBLEM);
		return actions;
	}

	private static void addIf(List<String> actions, boolean condition, String action) {
		if (condition) {
			actions.add(action);
		}
	}

}
