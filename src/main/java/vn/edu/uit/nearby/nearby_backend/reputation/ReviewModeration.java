package vn.edu.uit.nearby.nearby_backend.reputation;

import java.util.Optional;
import java.util.UUID;

/**
 * What Moderation does to reviews (FR-RP-11, FR-MD-01/02/07, UC-AD-02, UC-AD-06;
 * registers RP-W1, RP-W4, MD-W1). Reputation never listens to Moderation (plan D1);
 * Moderation calls this facade, which joins the caller's database transaction.
 */
public interface ReviewModeration {

	/**
	 * A review as a report target or dispute evidence (W03, W07), any status; negative
	 * tags included because moderators are not the public.
	 */
	Optional<ModeratedReview> find(UUID reviewId);

	/**
	 * {@code tab:sm-review} → HIDDEN, publishes {@code ReviewHidden}, and the reviewee's
	 * score is recomputed without the review. Hiding a hidden review changes nothing.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code REVIEW_NOT_FOUND}
	 */
	void hide(UUID reviewId, UUID moderatorId, String reason);

}
