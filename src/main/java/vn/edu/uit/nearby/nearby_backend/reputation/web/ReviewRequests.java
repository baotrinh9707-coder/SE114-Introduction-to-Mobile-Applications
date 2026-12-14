package vn.edu.uit.nearby.nearby_backend.reputation.web;

import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewDraft;

/**
 * The A26 form (REV field rules: stars 1-5, tags of the star band, comment ≤ 500).
 */
public final class ReviewRequests {

	static final int MAX_TAGS = 9;

	private ReviewRequests() {
	}

	@Schema(name = "SubmitReviewRequest")
	public record SubmitReview(@NotNull @Min(1) @Max(5) Integer stars,
			@Schema(description = "Codes from GET /review-tags; may be empty") @Size(
					max = MAX_TAGS) @Nullable List<@NotBlank String> tagCodes,
			@Schema(description = "\"Muốn giao dịch lại?\"") @NotNull Boolean wouldTradeAgain,
			@Size(max = 500) @Nullable String comment) {

		ReviewDraft toDraft() {
			return new ReviewDraft(stars, tagCodes == null ? List.of() : tagCodes, wouldTradeAgain, comment);
		}

	}

	@Schema(name = "EditReviewRequest")
	public record EditReview(@NotNull @Min(1) @Max(5) Integer stars,
			@Size(max = MAX_TAGS) @Nullable List<@NotBlank String> tagCodes, @NotNull Boolean wouldTradeAgain,
			@Size(max = 500) @Nullable String comment,
			@Schema(description = "The version of the review being edited") @NotNull Long version) {

		ReviewDraft toDraft() {
			return new ReviewDraft(stars, tagCodes == null ? List.of() : tagCodes, wouldTradeAgain, comment);
		}

	}

}
