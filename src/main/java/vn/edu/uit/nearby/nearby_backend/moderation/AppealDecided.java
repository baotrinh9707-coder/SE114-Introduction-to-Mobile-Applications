package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

/**
 * Another moderator decided an appeal (UC-AD-05, appB). A lifted sanction also restores
 * the account through identity ({@code SanctionLifted}).
 *
 * @param outcome SANCTION_UPHELD or SANCTION_LIFTED
 */
public record AppealDecided(UUID appealId, UUID sanctionId, UUID userId, String outcome, String note,
		Instant occurredAt) {

}
