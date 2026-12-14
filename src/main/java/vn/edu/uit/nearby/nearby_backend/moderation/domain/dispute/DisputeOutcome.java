package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

/**
 * The two results of UC-AD-06; also {@code disputes.proposed_outcome} (plan D7).
 */
public enum DisputeOutcome {

	UPHELD(DisputeStatus.RESOLVED_UPHELD), REJECTED(DisputeStatus.RESOLVED_REJECTED);

	private final DisputeStatus status;

	DisputeOutcome(DisputeStatus status) {
		this.status = status;
	}

	public DisputeStatus status() {
		return status;
	}

}
