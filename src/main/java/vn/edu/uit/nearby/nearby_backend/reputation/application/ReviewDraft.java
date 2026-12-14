package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * The A26 form (UC-RV-01 steps 3-5): stars, tag codes, "Muốn giao dịch lại?", comment.
 */
public record ReviewDraft(int stars, List<String> tagCodes, boolean wouldTradeAgain, @Nullable String comment) {

	public ReviewDraft {
		tagCodes = tagCodes == null ? List.of() : List.copyOf(tagCodes);
	}

}
