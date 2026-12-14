package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * The checked text and references of a new dispute (dictionary {@code disputes}:
 * {@code reason_code} ≤ 30 and {@code description} ≤ 1000, both required;
 * {@code review_id} for REVIEW, {@code appointment_id} for NO_SHOW).
 */
record DisputeClaim(String reasonCode, String description) {

	static final int MAX_REASON_CODE_LENGTH = 30;

	static final int MAX_DESCRIPTION_LENGTH = 1000;

	static DisputeClaim of(NewDispute request) {
		if (request.raisedBy().equals(request.againstUserId())) {
			throw new IllegalArgumentException("A dispute needs two different parties.");
		}
		NewDispute.Subject subject = request.subject();
		if (request.type() == DisputeType.REVIEW && subject.reviewId() == null) {
			throw InvalidRequestException.invalidField("reviewId", "is required for a REVIEW dispute");
		}
		if (request.type() == DisputeType.NO_SHOW && subject.appointmentId() == null) {
			throw InvalidRequestException.invalidField("appointmentId", "is required for a NO_SHOW dispute");
		}
		return new DisputeClaim(required("reasonCode", request.reasonCode(), MAX_REASON_CODE_LENGTH),
				required("description", request.description(), MAX_DESCRIPTION_LENGTH));
	}

	private static String required(String field, @Nullable String raw, int maxLength) {
		if (raw == null || raw.isBlank()) {
			throw InvalidRequestException.invalidField(field, "must not be blank");
		}
		String value = raw.strip();
		if (value.length() > maxLength) {
			throw InvalidRequestException.invalidField(field, "must be at most " + maxLength + " characters");
		}
		return value;
	}

}
