package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;

/**
 * {@code reports.action_taken} (FR-MD-02) and the targets each one fits (plan R5): the
 * content actions only on their own content, the account actions on the target's owner or
 * author for every target type.
 */
public enum ReportAction {

	NONE(EnumSet.allOf(ReportTargetType.class)), REMOVE_LISTING(EnumSet.of(ReportTargetType.LISTING)),
	HIDE_REVIEW(EnumSet.of(ReportTargetType.REVIEW)), WARN(EnumSet.allOf(ReportTargetType.class)),
	SUSPEND(EnumSet.allOf(ReportTargetType.class)), BAN(EnumSet.allOf(ReportTargetType.class));

	private final Set<ReportTargetType> targets;

	ReportAction(Set<ReportTargetType> targets) {
		this.targets = targets;
	}

	public boolean isApplicableTo(ReportTargetType targetType) {
		return targets.contains(targetType);
	}

	/**
	 * The sanction an account action issues on {@code target_user_id} through UC-AD-04.
	 */
	public Optional<SanctionType> sanctionType() {
		return switch (this) {
			case WARN -> Optional.of(SanctionType.WARNING);
			case SUSPEND -> Optional.of(SanctionType.SUSPENSION);
			case BAN -> Optional.of(SanctionType.PERMANENT_BAN);
			case NONE, REMOVE_LISTING, HIDE_REVIEW -> Optional.empty();
		};
	}

	public boolean isAccountAction() {
		return sanctionType().isPresent();
	}

}
