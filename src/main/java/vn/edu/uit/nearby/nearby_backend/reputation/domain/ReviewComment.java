package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * Optional comment of at most 500 characters (FR-RP-02); blank means none.
 */
public record ReviewComment(@Nullable String text) {

	public static final int MAX_CHARS = 500;

	public ReviewComment {
		text = text == null || text.isBlank() ? null : text.strip();
		if (text != null && text.codePointCount(0, text.length()) > MAX_CHARS) {
			throw InvalidRequestException.invalidField("comment", "The comment must have at most 500 characters.");
		}
	}

}
