package vn.edu.uit.nearby.nearby_backend.reputation.domain;

/**
 * Confirmed penalties that count (BR-13): upheld reports, confirmed no-shows and
 * uncontested late cancellations.
 */
public record PenaltyCounts(int upheldReports, int noShows, int lateCancels) {

	public static final PenaltyCounts NONE = new PenaltyCounts(0, 0, 0);

	public PenaltyCounts {
		if (upheldReports < 0 || noShows < 0 || lateCancels < 0) {
			throw new IllegalArgumentException("Penalty counts cannot be negative");
		}
	}

	/**
	 * FR-RP-07: P = report × upheld reports + no-show × (no-shows + late cancellations).
	 */
	public int points(int perReport, int perNoShow) {
		return perReport * upheldReports + perNoShow * (noShows + lateCancels);
	}

}
