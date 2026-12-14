package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * 1 to 5 stars (FR-RP-02, REV field rules); normalised r = (stars − 1) / 4 (FR-RP-07).
 */
public record StarRating(int value) {

	public static final int MIN = 1;

	public static final int MAX = 5;

	private static final int POSITIVE_FROM = 4;

	private static final int NEGATIVE_UP_TO = 2;

	public StarRating {
		if (value < MIN || value > MAX) {
			throw InvalidRequestException.invalidField("stars", "Stars must be between 1 and 5.");
		}
	}

	public double normalised() {
		return (value - MIN) / (double) (MAX - MIN);
	}

	/**
	 * FR-RP-02: positive tags for 4 and 5 stars, negative for 1 and 2, both for 3.
	 */
	public boolean allows(TagPolarity polarity) {
		return switch (polarity) {
			case POSITIVE -> value > NEGATIVE_UP_TO;
			case NEGATIVE -> value < POSITIVE_FROM;
		};
	}

}
