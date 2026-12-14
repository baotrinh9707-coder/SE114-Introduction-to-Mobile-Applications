package vn.edu.uit.nearby.nearby_backend.reputation.domain;

/**
 * {@code reputation_penalties.status} (plan D2): PENDING until the dispute window of a
 * late cancellation ends (D3), APPLIED while it counts, REVERSED by a dispute (FR-RP-11).
 */
public enum PenaltyStatus {

	PENDING, APPLIED, REVERSED

}
