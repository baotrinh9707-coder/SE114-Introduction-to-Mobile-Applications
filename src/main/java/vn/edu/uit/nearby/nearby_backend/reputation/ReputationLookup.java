package vn.edu.uit.nearby.nearby_backend.reputation;

import java.util.UUID;

/**
 * The current reputation of a user for other modules (Moderation W03 "uy tín của người bị
 * báo cáo"); 50 / NEW for a user without a snapshot (plan D10).
 */
public interface ReputationLookup {

	CurrentReputation current(UUID userId);

}
