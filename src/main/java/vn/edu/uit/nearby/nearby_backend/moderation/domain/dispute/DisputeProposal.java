package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import java.time.Instant;
import java.util.UUID;

/**
 * A decision with a money action waiting for a Finance approval by another person
 * (UC-AD-06 steps 5–7, plan D7).
 */
public record DisputeProposal(DisputeOutcome outcome, DisputeActions actions, String note, UUID proposedBy,
		Instant proposedAt) {

}
