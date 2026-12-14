package vn.edu.uit.nearby.nearby_backend.shared.constant;

public final class ErrorCodes {

	public static final String PROBLEM_TYPE_BASE = "https://nearby.uit.edu.vn/problems/";

	public static final String UNAUTHENTICATED = "UNAUTHENTICATED";

	public static final String ACCESS_DENIED = "ACCESS_DENIED";

	public static final String VALIDATION_FAILED = "VALIDATION_FAILED";

	public static final String CONCURRENT_MODIFICATION = "CONCURRENT_MODIFICATION";

	public static final String DATA_CONFLICT = "DATA_CONFLICT";

	public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

	public static final String RATE_LIMITED = "RATE_LIMITED";

	public static final String INVALID_CURSOR = "INVALID_CURSOR";

	public static final String IDEMPOTENCY_KEY_REQUIRED = "IDEMPOTENCY_KEY_REQUIRED";

	public static final String DUPLICATE_REQUEST = "DUPLICATE_REQUEST";

	public static final String IDEMPOTENCY_CONFLICT = "IDEMPOTENCY_CONFLICT";

	public static final String INVALID_EMAIL = "INVALID_EMAIL";

	public static final String INVALID_PHONE = "INVALID_PHONE";

	public static final String OTP_INVALID = "OTP_INVALID";

	public static final String OTP_EXPIRED = "OTP_EXPIRED";

	public static final String OTP_ATTEMPTS_EXCEEDED = "OTP_ATTEMPTS_EXCEEDED";

	public static final String OTP_RATE_LIMITED = "OTP_RATE_LIMITED";

	public static final String SMS_UNAVAILABLE = "SMS_UNAVAILABLE";

	public static final String PHONE_ALREADY_REGISTERED = "PHONE_ALREADY_REGISTERED";

	public static final String CONSENT_REQUIRED = "CONSENT_REQUIRED";

	public static final String POLICY_VERSION_STALE = "POLICY_VERSION_STALE";

	public static final String LOGIN_LOCKED = "LOGIN_LOCKED";

	public static final String RESET_TOKEN_INVALID = "RESET_TOKEN_INVALID";

	public static final String CURRENT_PASSWORD_INVALID = "CURRENT_PASSWORD_INVALID";

	public static final String PASSWORD_REUSED = "PASSWORD_REUSED";

	public static final String EMAIL_UNAVAILABLE = "EMAIL_UNAVAILABLE";

	public static final String EMAIL_NOT_SET = "EMAIL_NOT_SET";

	public static final String WEAK_PASSWORD = "WEAK_PASSWORD";

	public static final String INVALID_VERIFICATION_TOKEN = "INVALID_VERIFICATION_TOKEN";

	public static final String INVALID_CREDENTIALS = "INVALID_CREDENTIALS";

	public static final String ACCOUNT_SUSPENDED = "ACCOUNT_SUSPENDED";

	public static final String ACCOUNT_BANNED = "ACCOUNT_BANNED";

	public static final String INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN";

	public static final String REFRESH_TOKEN_REUSED = "REFRESH_TOKEN_REUSED";

	public static final String USER_NOT_FOUND = "USER_NOT_FOUND";

	public static final String INVALID_IMAGE = "INVALID_IMAGE";

	public static final String INVALID_AVATAR_KEY = "INVALID_AVATAR_KEY";

	public static final String AVATAR_NOT_UPLOADED = "AVATAR_NOT_UPLOADED";

	public static final String OUTDATED_TERMS_VERSION = "OUTDATED_TERMS_VERSION";

	public static final String LOCATION_CONSENT_REQUIRED = "LOCATION_CONSENT_REQUIRED";

	public static final String CHECK_IN_WINDOW_CLOSED = "CHECK_IN_WINDOW_CLOSED";

	public static final String CHECK_IN_NONCE_INVALID = "CHECK_IN_NONCE_INVALID";

	public static final String CHECK_IN_FIX_STALE = "CHECK_IN_FIX_STALE";

	public static final String ACCOUNT_STATUS_CONFLICT = "ACCOUNT_STATUS_CONFLICT";

	public static final String ACCOUNT_DELETION_BLOCKED = "ACCOUNT_DELETION_BLOCKED";

	public static final String CANNOT_DELETE_ADMIN = "CANNOT_DELETE_ADMIN";

	public static final String NAME_CHANGE_TOO_SOON = "NAME_CHANGE_TOO_SOON";

	public static final String CANNOT_BLOCK_SELF = "CANNOT_BLOCK_SELF";

	public static final String CONTACT_NOT_ALLOWED = "CONTACT_NOT_ALLOWED";

	public static final String AREA_VERIFICATION_REJECTED = "AREA_VERIFICATION_REJECTED";

	public static final String AREA_RATE_LIMITED = "AREA_RATE_LIMITED";

	public static final String AREA_LIMIT_REACHED = "AREA_LIMIT_REACHED";

	public static final String AREA_NOT_FOUND = "AREA_NOT_FOUND";

	public static final String AREA_STATUS_CONFLICT = "AREA_STATUS_CONFLICT";

	public static final String OUT_OF_RENEW_RADIUS = "OUT_OF_RENEW_RADIUS";

	public static final String AREA_HAS_OPEN_TRANSACTIONS = "AREA_HAS_OPEN_TRANSACTIONS";

	public static final String INVALID_RANGE = "INVALID_RANGE";

	public static final String OUT_OF_RANGE = "OUT_OF_RANGE";

	public static final String PIN_OUTSIDE_AREA = "PIN_OUTSIDE_AREA";

	public static final String TRADING_GATE_FAILED = "TRADING_GATE_FAILED";

	public static final String LISTING_NOT_FOUND = "LISTING_NOT_FOUND";

	public static final String INVALID_LISTING_STATE = "INVALID_LISTING_STATE";

	public static final String IMAGE_INVALID = "IMAGE_INVALID";

	public static final String IMAGE_NOT_FOUND = "IMAGE_NOT_FOUND";

	public static final String SELF_ACTION_NOT_ALLOWED = "SELF_ACTION_NOT_ALLOWED";

	public static final String CONVERSATION_NOT_FOUND = "CONVERSATION_NOT_FOUND";

	public static final String CONVERSATION_CLOSED = "CONVERSATION_CLOSED";

	public static final String MESSAGE_TOO_LONG = "MESSAGE_TOO_LONG";

	public static final String CHAT_RATE_LIMITED = "CHAT_RATE_LIMITED";

	public static final String NOTIFICATION_NOT_FOUND = "NOTIFICATION_NOT_FOUND";

	public static final String CATEGORY_INACTIVE = "CATEGORY_INACTIVE";

	public static final String LISTING_DAILY_LIMIT = "LISTING_DAILY_LIMIT";

	public static final String LISTING_OPEN_LIMIT = "LISTING_OPEN_LIMIT";

	public static final String LISTING_HAS_OPEN_TRANSACTIONS = "LISTING_HAS_OPEN_TRANSACTIONS";

	public static final String BUMP_TOO_SOON = "BUMP_TOO_SOON";

	public static final String BUMP_LIMIT_REACHED = "BUMP_LIMIT_REACHED";

	public static final String VERSION_CONFLICT = "VERSION_CONFLICT";

	public static final String TRANSACTION_NOT_FOUND = "TRANSACTION_NOT_FOUND";

	public static final String LISTING_NOT_AVAILABLE = "LISTING_NOT_AVAILABLE";

	public static final String LISTING_AREA_EXPIRED = "LISTING_AREA_EXPIRED";

	public static final String OFFER_ALREADY_OPEN = "OFFER_ALREADY_OPEN";

	public static final String INVALID_OFFER_PRICE = "INVALID_OFFER_PRICE";

	public static final String TRANSACTION_NOT_OFFERED = "TRANSACTION_NOT_OFFERED";

	public static final String TRANSACTION_ALREADY_ACCEPTED = "TRANSACTION_ALREADY_ACCEPTED";

	public static final String LISTING_ALREADY_RESERVED = "LISTING_ALREADY_RESERVED";

	public static final String TRANSACTION_NOT_ACCEPTED = "TRANSACTION_NOT_ACCEPTED";

	public static final String CONFIRMATION_RECORDED = "CONFIRMATION_RECORDED";

	public static final String DISPUTE_OPEN = "DISPUTE_OPEN";

	public static final String SALE_DENY_WINDOW_CLOSED = "SALE_DENY_WINDOW_CLOSED";

	public static final String COUNTERPART_UNAVAILABLE = "COUNTERPART_UNAVAILABLE";

	public static final String NOT_A_CHAT_PARTNER = "NOT_A_CHAT_PARTNER";

	public static final String APPOINTMENT_NOT_FOUND = "APPOINTMENT_NOT_FOUND";

	public static final String INVALID_APPOINTMENT_STATE = "INVALID_APPOINTMENT_STATE";

	// Reputation (FR-RP-02..04, UC-RV-01)

	public static final String REVIEW_WINDOW_CLOSED = "REVIEW_WINDOW_CLOSED";

	public static final String REVIEW_EXISTS = "REVIEW_EXISTS";

	public static final String TX_STATE_CONFLICT = "TX_STATE_CONFLICT";

	public static final String INVALID_REVIEW_STATE = "INVALID_REVIEW_STATE";

	public static final String REVIEW_NOT_FOUND = "REVIEW_NOT_FOUND";

	// Payment (FR-PM, plan docs/plans/payment-plan.md)

	public static final String SAFE_PAYMENT_LIMIT = "SAFE_PAYMENT_LIMIT";

	public static final String PAYMENT_ALREADY_INITIATED = "PAYMENT_ALREADY_INITIATED";

	public static final String GATEWAY_UNAVAILABLE = "GATEWAY_UNAVAILABLE";

	public static final String PAYMENT_ALREADY_RELEASED = "PAYMENT_ALREADY_RELEASED";

	public static final String PAYMENT_METHOD_UNAVAILABLE = "PAYMENT_METHOD_UNAVAILABLE";

	public static final String INVALID_BANK = "INVALID_BANK";

	public static final String INVALID_ACCOUNT_NUMBER = "INVALID_ACCOUNT_NUMBER";

	public static final String PAYMENT_NOT_FOUND = "PAYMENT_NOT_FOUND";

	public static final String PAYMENT_STATUS_CONFLICT = "PAYMENT_STATUS_CONFLICT";

	public static final String PAYOUT_ACCOUNT_UNAVAILABLE = "PAYOUT_ACCOUNT_UNAVAILABLE";

	public static final String REFUND_NOT_FOUND = "REFUND_NOT_FOUND";

	public static final String PAYOUT_BATCH_NOT_FOUND = "PAYOUT_BATCH_NOT_FOUND";

	public static final String PAYMENT_PROVIDER_UNKNOWN = "PAYMENT_PROVIDER_UNKNOWN";

	// End of Payment block

	// Moderation (FR-MD, plan docs/plans/moderation-admin-plan.md)

	public static final String REPORT_DUPLICATE = "REPORT_DUPLICATE";

	public static final String SELF_REPORT_NOT_ALLOWED = "SELF_REPORT_NOT_ALLOWED";

	public static final String REASON_REQUIRED = "REASON_REQUIRED";

	public static final String ADMIN_TARGET_FORBIDDEN = "ADMIN_TARGET_FORBIDDEN";

	public static final String SAME_OPERATOR_FORBIDDEN = "SAME_OPERATOR_FORBIDDEN";

	public static final String INVALID_REPORT_ACTION = "INVALID_REPORT_ACTION";

	public static final String INVALID_DISPUTE_ACTION = "INVALID_DISPUTE_ACTION";

	public static final String DISPUTE_WINDOW_CLOSED = "DISPUTE_WINDOW_CLOSED";

	public static final String APPEAL_WINDOW_CLOSED = "APPEAL_WINDOW_CLOSED";

	public static final String APPEAL_EXISTS = "APPEAL_EXISTS";

	public static final String SANCTION_ALREADY_ACTIVE = "SANCTION_ALREADY_ACTIVE";

	public static final String REPORT_STATUS_CONFLICT = "REPORT_STATUS_CONFLICT";

	public static final String DISPUTE_STATUS_CONFLICT = "DISPUTE_STATUS_CONFLICT";

	public static final String SANCTION_STATUS_CONFLICT = "SANCTION_STATUS_CONFLICT";

	public static final String APPEAL_STATUS_CONFLICT = "APPEAL_STATUS_CONFLICT";

	public static final String REPORT_NOT_FOUND = "REPORT_NOT_FOUND";

	public static final String DISPUTE_NOT_FOUND = "DISPUTE_NOT_FOUND";

	public static final String SANCTION_NOT_FOUND = "SANCTION_NOT_FOUND";

	public static final String APPEAL_NOT_FOUND = "APPEAL_NOT_FOUND";

	// End of Moderation block

	// Admin Console (FR-AD-01..04, plan docs/plans/moderation-admin-plan.md)

	public static final String TOTP_ENROLLMENT_REQUIRED = "TOTP_ENROLLMENT_REQUIRED";

	public static final String PASSWORD_CHANGE_REQUIRED = "PASSWORD_CHANGE_REQUIRED";

	public static final String ADMIN_STEP_TOKEN_INVALID = "ADMIN_STEP_TOKEN_INVALID";

	public static final String ADMIN_SESSION_REQUIRED = "ADMIN_SESSION_REQUIRED";

	public static final String ADMIN_SESSION_EXPIRED = "ADMIN_SESSION_EXPIRED";

	public static final String TOTP_UNAVAILABLE = "TOTP_UNAVAILABLE";

	public static final String LAST_SUPER_ADMIN = "LAST_SUPER_ADMIN";

	public static final String STAFF_NOT_FOUND = "STAFF_NOT_FOUND";

	public static final String STAFF_STATUS_CONFLICT = "STAFF_STATUS_CONFLICT";

	public static final String INVALID_STATISTICS_RANGE = "INVALID_STATISTICS_RANGE";

	// End of Admin block

	private ErrorCodes() {
	}

}
