package vn.edu.uit.nearby.nearby_backend.identity;

import java.time.Instant;
import java.util.UUID;

/**
 * Account effects of a moderation sanction (FR-MD-05, FR-ID-19, BR-14, BR-15; moderation
 * plan D1). Moderation owns the sanction record and decides; identity changes the account
 * status, ends the sessions and publishes {@link UserSanctioned} / {@link SanctionLifted}
 * for listing, transaction and chat. Every method joins the caller's database transaction
 * ({@code Propagation.MANDATORY}), so the record and its effect commit together.
 */
public interface AccountSanctions {

	/**
	 * BR-15: a moderator never sanctions their own account or a staff account.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * 403 {@code ADMIN_TARGET_FORBIDDEN}
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException 404
	 * {@code USER_NOT_FOUND} for an unknown or deleted account
	 */
	void requireSanctionable(UUID userId, UUID moderatorId);

	/**
	 * ACTIVE → SUSPENDED until {@code until}; sessions end at once.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException 409
	 * {@code ACCOUNT_STATUS_CONFLICT} unless ACTIVE
	 */
	void suspend(UUID userId, Instant until);

	/**
	 * ACTIVE or SUSPENDED → BANNED; sessions end at once.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException 409
	 * {@code ACCOUNT_STATUS_CONFLICT} otherwise
	 */
	void ban(UUID userId);

	/**
	 * A lifted sanction (accepted appeal, moderator lift): SUSPENDED or BANNED → ACTIVE.
	 * An account that is not sanctioned any more is left as it is.
	 */
	void restore(UUID userId);

}
