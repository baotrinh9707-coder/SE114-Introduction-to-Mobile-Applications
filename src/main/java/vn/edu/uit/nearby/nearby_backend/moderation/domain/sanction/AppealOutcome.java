package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

/**
 * The two results of UC-AD-05 (FR-MD-06).
 */
public enum AppealOutcome {

	SANCTION_UPHELD(AppealStatus.SANCTION_UPHELD), SANCTION_LIFTED(AppealStatus.SANCTION_LIFTED);

	private final AppealStatus status;

	AppealOutcome(AppealStatus status) {
		this.status = status;
	}

	public AppealStatus status() {
		return status;
	}

}
