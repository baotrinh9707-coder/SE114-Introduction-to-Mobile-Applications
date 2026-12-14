package vn.edu.uit.nearby.nearby_backend.moderation.application;

/**
 * The {@code audit_log.action} values of moderation commands and sensitive reads
 * (FR-AD-03, {@code tab:audit}; plan R14, R15). One row per command.
 */
enum ModerationAuditAction {

	REPORT_CLAIMED, REPORT_REASSIGNED, REPORT_UPHELD, REPORT_DISMISSED, USER_WARNED, USER_SUSPENDED, USER_BANNED,
	SANCTION_LIFTED, APPEAL_CLAIMED, APPEAL_DECIDED, DISPUTE_CLAIMED, DISPUTE_EVIDENCE_ADDED, DISPUTE_RESOLVED,
	DISPUTE_PROPOSED, DISPUTE_PROPOSAL_APPROVED, DISPUTE_PROPOSAL_REJECTED, USER_360_VIEWED, DISPUTE_TRANSCRIPT_VIEWED

}
