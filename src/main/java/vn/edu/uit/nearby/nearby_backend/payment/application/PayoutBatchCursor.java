package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorInstant;

/**
 * Keyset position in the payout batch list (BG-3): a batch is keyed by its string ref, so
 * the shared {@code CursorPage.Cursor} (time and UUID) does not fit. Same opaque format.
 */
record PayoutBatchCursor(Instant batchedAt, String batchRef) {

	private static final String SEPARATOR = "|";

	String encode() {
		String raw = CursorInstant.format(batchedAt) + SEPARATOR + batchRef;
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	static Optional<PayoutBatchCursor> decode(@Nullable String token) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		try {
			String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
			int separatorIndex = raw.indexOf(SEPARATOR);
			String batchRef = raw.substring(separatorIndex + 1);
			if (separatorIndex <= 0 || batchRef.isBlank()) {
				throw new IllegalArgumentException("no batch ref");
			}
			return Optional.of(new PayoutBatchCursor(CursorInstant.parse(raw.substring(0, separatorIndex)), batchRef));
		}
		catch (IllegalArgumentException | IndexOutOfBoundsException | DateTimeException ex) {
			throw new InvalidRequestException(ErrorCodes.INVALID_CURSOR, "The pagination cursor is invalid.");
		}
	}

}
