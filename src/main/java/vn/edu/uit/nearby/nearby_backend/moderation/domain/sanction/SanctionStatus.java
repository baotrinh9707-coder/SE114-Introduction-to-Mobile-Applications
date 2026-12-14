package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

/**
 * The sanction rows of {@code tab:sm-moderation}: an ACTIVE suspension EXPIRES at its
 * end; an ACTIVE sanction is LIFTED by an accepted appeal or by a moderator.
 */
public enum SanctionStatus {

	ACTIVE, EXPIRED, LIFTED

}
