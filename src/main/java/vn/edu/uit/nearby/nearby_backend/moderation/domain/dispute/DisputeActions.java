package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * The actions of one dispute decision, checked against the dispute type (plan R19): never
 * both REFUND and RELEASE, money actions only where money is at stake, HIDE_REVIEW only
 * on a REVIEW dispute.
 */
public record DisputeActions(Set<DisputeAction> actions) {

	public DisputeActions {
		actions = Set.copyOf(actions);
	}

	/**
	 * @throws UnprocessableRequestException 422 {@code INVALID_DISPUTE_ACTION}
	 */
	public static DisputeActions forType(DisputeType type, Set<DisputeAction> actions) {
		if (actions.contains(DisputeAction.REFUND) && actions.contains(DisputeAction.RELEASE)) {
			throw invalid("REFUND and RELEASE exclude each other.", type);
		}
		if (!type.involvesMoney() && actions.stream().anyMatch(DisputeAction::movesMoney)) {
			throw invalid("A " + type.name() + " dispute has no money to refund or release.", type);
		}
		if (type != DisputeType.REVIEW && actions.contains(DisputeAction.HIDE_REVIEW)) {
			throw invalid("HIDE_REVIEW applies only to a REVIEW dispute.", type);
		}
		return new DisputeActions(actions);
	}

	static DisputeActions fromColumn(String @Nullable [] column) {
		Set<DisputeAction> actions = EnumSet.noneOf(DisputeAction.class);
		if (column != null) {
			Arrays.stream(column).map(DisputeAction::valueOf).forEach(actions::add);
		}
		return new DisputeActions(actions);
	}

	public boolean movesMoney() {
		return actions.stream().anyMatch(DisputeAction::movesMoney);
	}

	public boolean contains(DisputeAction action) {
		return actions.contains(action);
	}

	String[] toColumn() {
		return actions.stream().sorted().map(DisputeAction::name).toArray(String[]::new);
	}

	private static UnprocessableRequestException invalid(String message, DisputeType type) {
		return new UnprocessableRequestException(ErrorCodes.INVALID_DISPUTE_ACTION, message,
				Map.of("type", type.name()));
	}

}
