package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * The seven states of SRS table {@code tab:sm-tx}. OFFERED and ACCEPTED are open; the
 * other five are final and no action leaves them.
 */
public enum TransactionStatus {

	OFFERED, ACCEPTED, COMPLETED, REJECTED, WITHDRAWN, EXPIRED, CANCELLED;

	private static final Set<TransactionStatus> OPEN = EnumSet.of(OFFERED, ACCEPTED);

	public boolean isOpen() {
		return OPEN.contains(this);
	}

	public boolean isFinal() {
		return !isOpen();
	}

	/**
	 * OFFERED and ACCEPTED: the states that block a listing change, an area removal or an
	 * account deletion.
	 */
	public static Set<TransactionStatus> openStatuses() {
		return EnumSet.copyOf(OPEN);
	}

}
