package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * UC-AD-06 step 4: the moderator's outcome, actions and the reason shown to both parties.
 */
public record DisputeResolution(UUID moderatorId, DisputeOutcome outcome, Set<DisputeAction> actions,
		@Nullable String note) {

}
