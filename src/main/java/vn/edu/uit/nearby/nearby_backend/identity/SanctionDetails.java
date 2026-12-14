package vn.edu.uit.nearby.nearby_backend.identity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Implemented by moderation, so the 403 {@code ACCOUNT_SUSPENDED} /
 * {@code ACCOUNT_BANNED} answer of a sign-in shows the sanction's reason and how to
 * appeal it (FR-ID-19, FR-MD-06, A36; moderation plan D4). Without an implementation the
 * answer keeps the reason of the audit log.
 */
public interface SanctionDetails {

	/**
	 * @return the ACTIVE suspension or ban of the user
	 */
	Optional<ActiveSanction> activeAccountSanctionOf(UUID userId);

	/**
	 * @param appealDeadline the last instant an appeal is accepted; null once an appeal
	 * was submitted or the window closed
	 */
	record ActiveSanction(UUID sanctionId, String reason, @Nullable Instant appealDeadline) {

	}

}
