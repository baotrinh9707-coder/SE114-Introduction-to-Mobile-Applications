package vn.edu.uit.nearby.nearby_backend.identity.domain;

/**
 * Actions the identity module writes to {@code audit_log}; other modules use their own
 * action names through {@code identity.AdminAudit}.
 */
public enum AuditAction {

	STAFF_CREATED, STAFF_ROLES_CHANGED, STAFF_DISABLED, STAFF_TOTP_RESET

}
