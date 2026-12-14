package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SuspensionDays;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * The action a moderator picks when upholding a report, with the suspension length for
 * SUSPEND (FR-MD-05 "1, 7 hoặc 30 ngày").
 */
public record ChosenAction(ReportAction action, Optional<SuspensionDays> suspension) {

	/**
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException 400
	 * {@code VALIDATION_FAILED} on {@code durationDays} when SUSPEND has no 1/7/30 or
	 * another action has one
	 */
	public static ChosenAction of(ReportAction action, @Nullable Integer durationDays) {
		return new ChosenAction(action, SuspensionDays.requiredFor(action.sanctionType().orElse(null), durationDays));
	}

	public static ChosenAction none() {
		return of(ReportAction.NONE, null);
	}

	/**
	 * @throws UnprocessableRequestException 422 {@code INVALID_REPORT_ACTION} when the
	 * action does not fit the target (plan R5)
	 */
	public void requireApplicableTo(ReportTargetType targetType) {
		if (!action.isApplicableTo(targetType)) {
			throw new UnprocessableRequestException(ErrorCodes.INVALID_REPORT_ACTION,
					action.name() + " does not apply to a " + targetType.name() + " report.",
					Map.of("action", action.name(), "targetType", targetType.name()));
		}
	}

}
