package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.util.Map;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * The price and note of an offer (FR-TX-01, field group TRX): a free item is asked for at
 * 0 (BR-09); a listing that does not accept offers is bought at its list price; any other
 * offer is a positive amount. The price stays fixed for the life of the offer; to change
 * it the buyer withdraws and offers again.
 */
public record OfferTerms(long price, @Nullable String note) {

	public static final int MAX_NOTE_LENGTH = 300;

	/**
	 * @throws UnprocessableRequestException {@code INVALID_OFFER_PRICE}
	 * @throws InvalidRequestException {@code VALIDATION_FAILED} for a note over 300
	 * characters
	 */
	public static OfferTerms of(long offeredPrice, @Nullable String note, long listPrice, boolean acceptOffers) {
		if (!priceAllowed(offeredPrice, listPrice, acceptOffers)) {
			throw new UnprocessableRequestException(ErrorCodes.INVALID_OFFER_PRICE,
					expectation(listPrice, acceptOffers), Map.of("listPrice", listPrice));
		}
		return new OfferTerms(offeredPrice, normalisedNote(note));
	}

	private static boolean priceAllowed(long offered, long listPrice, boolean acceptOffers) {
		if (listPrice == 0) {
			return offered == 0;
		}
		if (!acceptOffers) {
			return offered == listPrice;
		}
		return offered > 0;
	}

	private static String expectation(long listPrice, boolean acceptOffers) {
		if (listPrice == 0) {
			return "A free item is requested at price 0.";
		}
		if (!acceptOffers) {
			return "This listing does not accept offers; the price must equal the list price.";
		}
		return "The offered price must be greater than 0.";
	}

	private static @Nullable String normalisedNote(@Nullable String note) {
		if (note == null || note.isBlank()) {
			return null;
		}
		String trimmed = note.strip();
		if (trimmed.length() > MAX_NOTE_LENGTH) {
			throw InvalidRequestException.invalidField("note", "must be at most 300 characters");
		}
		return trimmed;
	}

}
