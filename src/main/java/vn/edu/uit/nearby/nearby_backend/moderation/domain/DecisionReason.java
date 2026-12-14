package vn.edu.uit.nearby.nearby_backend.moderation.domain;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * The reason every moderation decision carries (field rules MOD "lý do bắt buộc với mọi
 * quyết định"). A missing one is 422 {@code REASON_REQUIRED} everywhere (plan D10,
 * FR-MD-02, UC-AD-06 E4).
 */
public record DecisionReason(String text) {

	public DecisionReason {
		if (text.isBlank()) {
			throw required();
		}
	}

	/**
	 * @throws UnprocessableRequestException 422 {@code REASON_REQUIRED} when blank
	 * @throws InvalidRequestException 400 {@code VALIDATION_FAILED} on field
	 * {@code reason} when longer than {@code maxLength}
	 */
	public static DecisionReason of(@Nullable String raw, int maxLength) {
		if (raw == null || raw.isBlank()) {
			throw required();
		}
		String text = raw.strip();
		if (text.length() > maxLength) {
			throw InvalidRequestException.invalidField("reason", "must be at most " + maxLength + " characters");
		}
		return new DecisionReason(text);
	}

	private static UnprocessableRequestException required() {
		return new UnprocessableRequestException(ErrorCodes.REASON_REQUIRED,
				"A reason is required for every moderation decision.");
	}

}
