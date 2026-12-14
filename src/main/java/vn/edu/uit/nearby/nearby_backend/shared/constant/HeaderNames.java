package vn.edu.uit.nearby.nearby_backend.shared.constant;

public final class HeaderNames {

	public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	public static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

	// Admin Console: trace id of an admin request, stored in audit_log.request_id
	// (FR-AD-03)

	public static final String REQUEST_ID = "X-Request-Id";

	// End of Admin block

	private HeaderNames() {
	}

}
