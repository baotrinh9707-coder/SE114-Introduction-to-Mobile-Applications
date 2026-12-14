package vn.edu.uit.nearby.nearby_backend.shared.constant;

public final class ApiPaths {

	public static final String API_PATTERN = "/api/**";

	public static final String API_V1 = "/api/v1";

	public static final String AUTH_BASE = API_V1 + "/auth";

	public static final String AUTH_PATTERN = AUTH_BASE + "/**";

	public static final String CURRENT_USER_BASE = API_V1 + "/users/me";

	public static final String CURRENT_USER_PATTERN = CURRENT_USER_BASE + "/**";

	public static final String AREAS_BASE = API_V1 + "/areas";

	public static final String USERS_BASE = API_V1 + "/users";

	public static final String PUBLIC_PROFILE = USERS_BASE + "/{userId}";

	public static final String PUBLIC_USER_LISTINGS = PUBLIC_PROFILE + "/listings";

	public static final String CURRENT_USER_FAVORITES = CURRENT_USER_BASE + "/favorites";

	public static final String LISTINGS_BASE = API_V1 + "/listings";

	public static final String LISTING_IMAGES_BASE = LISTINGS_BASE + "/images";

	public static final String LISTING_DETAIL = LISTINGS_BASE + "/{listingId}";

	public static final String MY_LISTINGS = LISTINGS_BASE + "/me";

	public static final String POSTING_ELIGIBILITY = LISTINGS_BASE + "/posting-eligibility";

	public static final String CONVERSATIONS_BASE = API_V1 + "/conversations";

	public static final String CHAT_IMAGES_BASE = API_V1 + "/chat-images";

	public static final String NOTIFICATIONS_BASE = API_V1 + "/notifications";

	public static final String BADGES = CURRENT_USER_BASE + "/badges";

	public static final String NOTIFICATION_PREFERENCES = CURRENT_USER_BASE + "/notification-preferences";

	public static final String DEVICES_BASE = API_V1 + "/devices";

	public static final String TRANSACTIONS_BASE = API_V1 + "/transactions";

	public static final String TRANSACTION_DETAIL = TRANSACTIONS_BASE + "/{transactionId}";

	public static final String APPOINTMENTS_BASE = API_V1 + "/appointments";

	public static final String CATEGORIES = API_V1 + "/categories";

	public static final String FEED = API_V1 + "/feed";

	public static final String SEARCH = API_V1 + "/search";

	public static final String MAP_LISTINGS = API_V1 + "/map/listings";

	public static final String ADMIN_BASE = API_V1 + "/admin";

	public static final String ADMIN_PATTERN = ADMIN_BASE + "/**";

	public static final String ADMIN_USERS_BASE = ADMIN_BASE + "/users";

	// Payment (FR-PM, plan docs/plans/payment-plan.md)

	public static final String PAYMENTS_BASE = API_V1 + "/payments";

	public static final String PAYMENT_WEBHOOKS_BASE = PAYMENTS_BASE + "/webhooks";

	public static final String PAYMENT_WEBHOOKS_PATTERN = PAYMENT_WEBHOOKS_BASE + "/**";

	public static final String PAYOUT_ACCOUNT = CURRENT_USER_BASE + "/payout-account";

	public static final String BANKS = API_V1 + "/banks";

	public static final String ADMIN_PAYMENTS = ADMIN_BASE + "/payments";

	public static final String ADMIN_REFUNDS = ADMIN_BASE + "/refunds";

	public static final String ADMIN_PAYOUT_BATCHES = ADMIN_BASE + "/payouts/batches";

	// End of Payment block

	public static final String TEST_BASE = "/api/test";

	public static final String TEST_PATTERN = TEST_BASE + "/**";

	public static final String WEBSOCKET_ENDPOINT = "/ws";

	public static final String WEBSOCKET_PATTERN = WEBSOCKET_ENDPOINT + "/**";

	public static final String ERROR = "/error";

	public static final String ACTUATOR_PATTERN = "/actuator/**";

	public static final String ACTUATOR_HEALTH_PATTERN = "/actuator/health/**";

	public static final String ACTUATOR_INFO = "/actuator/info";

	public static final String ACTUATOR_PROMETHEUS = "/actuator/prometheus";

	public static final String OPENAPI_DOCS_PATTERN = "/v3/api-docs/**";

	public static final String OPENAPI_DOCS_YAML = "/v3/api-docs.yaml";

	public static final String SWAGGER_UI_PATTERN = "/swagger-ui/**";

	public static final String SWAGGER_UI_PAGE = "/swagger-ui.html";

	// Reputation (FR-RP-02..05, A26, A11, A31)

	public static final String REVIEW_TAGS = API_V1 + "/review-tags";

	public static final String REVIEWS_BASE = API_V1 + "/reviews";

	public static final String TRANSACTION_REVIEW = TRANSACTION_DETAIL + "/review";

	public static final String TRANSACTION_REVIEWS = TRANSACTION_DETAIL + "/reviews";

	public static final String PUBLIC_USER_REVIEWS = PUBLIC_PROFILE + "/reviews";

	public static final String CURRENT_USER_REPUTATION = CURRENT_USER_BASE + "/reputation";

	// Moderation (FR-MD, plan docs/plans/moderation-admin-plan.md section 7)

	public static final String REPORT_REASONS = API_V1 + "/report-reasons";

	public static final String REPORTS_BASE = API_V1 + "/reports";

	public static final String MY_REPORTS = REPORTS_BASE + "/mine";

	public static final String EVIDENCE_IMAGES_BASE = API_V1 + "/evidence-images";

	public static final String DISPUTES_BASE = API_V1 + "/disputes";

	public static final String DISPUTE_DETAIL = DISPUTES_BASE + "/{disputeId}";

	public static final String SANCTIONS_BASE = API_V1 + "/sanctions";

	public static final String MY_SANCTIONS = SANCTIONS_BASE + "/mine";

	public static final String SANCTION_DETAIL = SANCTIONS_BASE + "/{sanctionId}";

	public static final String SANCTION_APPEAL = SANCTION_DETAIL + "/appeal";

	public static final String ADMIN_REPORTS = ADMIN_BASE + "/reports";

	public static final String ADMIN_SANCTIONS = ADMIN_BASE + "/sanctions";

	public static final String ADMIN_APPEALS = ADMIN_BASE + "/appeals";

	public static final String ADMIN_DISPUTES = ADMIN_BASE + "/disputes";

	public static final String ADMIN_USER_360 = ADMIN_USERS_BASE + "/{userId}/360";

	// End of Moderation block

	// Admin Console (FR-AD-01..04, W01, W02, W15, W16)

	public static final String ADMIN_AUTH_BASE = ADMIN_BASE + "/auth";

	public static final String ADMIN_AUTH_PATTERN = ADMIN_AUTH_BASE + "/**";

	public static final String ADMIN_STAFF = ADMIN_BASE + "/staff";

	public static final String ADMIN_STAFF_ASSIGNEES = ADMIN_STAFF + "/assignees";

	public static final String ADMIN_AUDIT_LOG = ADMIN_BASE + "/audit-log";

	public static final String ADMIN_STATISTICS = ADMIN_BASE + "/statistics";

	// End of Admin block

	private ApiPaths() {
	}

}
