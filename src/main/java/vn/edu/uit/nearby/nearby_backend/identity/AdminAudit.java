package vn.edu.uit.nearby.nearby_backend.identity;

/**
 * The append-only audit log of Admin Console actions (FR-AD-03, BR-15, plan D3). Every
 * command of W03–W16 calls it once, inside the transaction of the action itself: the
 * method requires an active transaction ({@code Propagation.MANDATORY}), so a failed
 * audit write rolls the admin action back ("Ghi audit lỗi: rollback hành động quản trị").
 * Reads never call it, except the sensitive reads of {@code tab:audit} (User 360, dispute
 * transcript).
 */
public interface AdminAudit {

	/**
	 * Appends one {@code audit_log} row with the actor's current Admin Console roles and
	 * the IP, user agent and request id of the current admin request (null outside one,
	 * for example in a job).
	 * @throws org.springframework.transaction.IllegalTransactionStateException without an
	 * active transaction
	 */
	void record(AuditRecord record);

}
