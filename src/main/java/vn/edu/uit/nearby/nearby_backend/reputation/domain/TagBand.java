package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * FR-RP-02, UC-RV-01 step 7 and E5 (reading S3): every chosen tag exists, is active, has
 * a polarity the stars allow and fits the reviewee's role. Zero tags are allowed.
 */
public final class TagBand {

	static final String FIELD = "tagCodes";

	private TagBand() {
	}

	/**
	 * @param requestedCodes the codes the reviewer chose
	 * @param catalogue the tags found for those codes
	 * @return the tags, without duplicates
	 * @throws UnprocessableRequestException 422 {@code VALIDATION_FAILED} with
	 * {@code errors[{field: "tagCodes"}]}
	 */
	public static Set<ReviewTag> select(Collection<String> requestedCodes, Map<String, ReviewTag> catalogue,
			StarRating stars, TradeSide reviewee) {
		Set<ReviewTag> selected = new LinkedHashSet<>();
		for (String code : requestedCodes) {
			ReviewTag tag = catalogue.get(code);
			if (tag == null || !tag.isActive()) {
				throw rejected("Unknown or inactive tag " + code + ".");
			}
			if (!stars.allows(tag.getPolarity())) {
				throw rejected("Tag " + code + " does not fit " + stars.value() + " stars.");
			}
			if (!tag.getAppliesTo().fits(reviewee)) {
				throw rejected("Tag " + code + " does not apply to a " + reviewee.name().toLowerCase() + ".");
			}
			selected.add(tag);
		}
		return selected;
	}

	private static UnprocessableRequestException rejected(String message) {
		return new UnprocessableRequestException(ErrorCodes.VALIDATION_FAILED, "The tags do not fit the review.",
				Map.of("errors", List.of(Map.of("field", FIELD, "message", message))));
	}

}
