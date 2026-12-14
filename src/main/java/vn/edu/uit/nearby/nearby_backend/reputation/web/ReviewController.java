package vn.edu.uit.nearby.nearby_backend.reputation.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewQueries;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewQueries.MyReviewView;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewQueries.PublicReviewView;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewQueries.ReputationPanelView;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewQueries.ReviewContextView;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewQueries.ReviewTagView;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewService;
import vn.edu.uit.nearby.nearby_backend.reputation.web.ReviewRequests.EditReview;
import vn.edu.uit.nearby.nearby_backend.reputation.web.ReviewRequests.SubmitReview;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.idempotency.Idempotent;

/**
 * Reviews and the trust panel (FR-RP-02..05, UC-RV-01; screens A26, A22, A11, A31).
 * Someone else's transaction or review is 404.
 */
@Tag(name = "Reviews", description = "Review the partner, public reviews, trust panel (FR-RP; A26, A11, A31)")
@RestController
public class ReviewController {

	private final ReviewService reviews;

	private final ReviewQueries queries;

	public ReviewController(ReviewService reviews, ReviewQueries queries) {
		this.reviews = reviews;
		this.queries = queries;
	}

	@Operation(operationId = "listReviewTags",
			summary = "Active review tags; the app shows positive ones for 4-5 stars, negative for 1-2, both for 3 "
					+ "(UC-RV-01 step 4)")
	@GetMapping(ApiPaths.REVIEW_TAGS)
	public List<ReviewTagView> tags() {
		return queries.activeTags();
	}

	@Operation(operationId = "getReviewContext",
			summary = "A26: partner, listing title, completion date, days left, my review and, once both are "
					+ "published, the partner's (UC-RV-01 steps 1-2)")
	@GetMapping(ApiPaths.TRANSACTION_REVIEW)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND: unknown or not the caller's")
	public ReviewContextView context(@PathVariable UUID transactionId) {
		return queries.context(CurrentUser.requireId(), transactionId);
	}

	@Operation(operationId = "submitReview",
			summary = "Review the partner of a COMPLETED transaction within 14 days (UC-RV-01, FR-RP-02..04)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = "UUID; resending the same key and body returns the stored response")
	@PostMapping(ApiPaths.TRANSACTION_REVIEWS)
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "201",
			description = "PENDING until the partner reviews or 3 days pass; PUBLISHED at once when the partner "
					+ "already reviewed (A1)")
	@ApiResponse(responseCode = "400",
			description = "VALIDATION_FAILED: stars outside 1-5, comment over 500 " + "| IDEMPOTENCY_KEY_REQUIRED")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: account not ACTIVE")
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND: unknown or not a party (E4)")
	@ApiResponse(responseCode = "409",
			description = "REVIEW_EXISTS: reviewId of the existing one (E2) "
					+ "| TX_STATE_CONFLICT: not COMPLETED (E3) | IDEMPOTENCY_CONFLICT")
	@ApiResponse(responseCode = "422", description = "REVIEW_WINDOW_CLOSED: closesAt (E1) "
			+ "| VALIDATION_FAILED: errors[tagCodes], a tag outside the star band, the partner's role or inactive (E5)")
	public MyReviewView submit(@PathVariable UUID transactionId, @Valid @RequestBody SubmitReview request) {
		return MyReviewView.of(reviews.submit(CurrentUser.requireId(), transactionId, request.toDraft()));
	}

	@Operation(operationId = "editReview", summary = "Edit my review while it is PENDING (FR-RP-04)")
	@PatchMapping(ApiPaths.REVIEWS_BASE + "/{reviewId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: account not ACTIVE")
	@ApiResponse(responseCode = "404", description = "REVIEW_NOT_FOUND: unknown or not the caller's")
	@ApiResponse(responseCode = "409",
			description = "INVALID_REVIEW_STATE: already published or hidden " + "| VERSION_CONFLICT: currentVersion")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: errors[tagCodes]")
	public MyReviewView edit(@PathVariable UUID reviewId, @Valid @RequestBody EditReview request) {
		return MyReviewView.of(reviews.edit(CurrentUser.requireId(), reviewId, request.toDraft(), request.version()));
	}

	@Operation(operationId = "listUserReviews",
			summary = "A user's published reviews, newest first: stars, positive tags, comment (FR-RP-05, A11)")
	@SecurityRequirements
	@GetMapping(ApiPaths.PUBLIC_USER_REVIEWS)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<PublicReviewView> userReviews(@PathVariable UUID userId,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return queries.publicReviews(userId, cursor, limit);
	}

	@Operation(operationId = "getMyReputation",
			summary = "A31 trust panel: score, tier, review and trade counts, negative feedback aggregated "
					+ "(FR-ID-12, FR-RP-05)")
	@GetMapping(ApiPaths.CURRENT_USER_REPUTATION)
	public ReputationPanelView myReputation() {
		return queries.ownReputation(CurrentUser.requireId());
	}

}
