package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * The length of a suspension: 1, 7 or 30 days (FR-MD-05,
 * {@code sanctions.duration_days}).
 */
public record SuspensionDays(int days) {

	private static final Set<Integer> ALLOWED = Set.of(1, 7, 30);

	private static final String FIELD = "durationDays";

	public SuspensionDays {
		if (!ALLOWED.contains(days)) {
			throw InvalidRequestException.invalidField(FIELD, "must be 1, 7 or 30");
		}
	}

	/**
	 * A suspension needs a length and every other sanction or action must not have one.
	 * @param type the sanction the duration belongs to, null for an action that issues
	 * none
	 * @throws InvalidRequestException 400 {@code VALIDATION_FAILED} on field
	 * {@code durationDays}
	 */
	public static Optional<SuspensionDays> requiredFor(@Nullable SanctionType type, @Nullable Integer days) {
		if (type != SanctionType.SUSPENSION) {
			if (days != null) {
				throw InvalidRequestException.invalidField(FIELD, "applies only to a suspension");
			}
			return Optional.empty();
		}
		if (days == null) {
			throw InvalidRequestException.invalidField(FIELD, "is required for a suspension");
		}
		return Optional.of(new SuspensionDays(days));
	}

	public Duration length() {
		return Duration.ofDays(days);
	}

}
