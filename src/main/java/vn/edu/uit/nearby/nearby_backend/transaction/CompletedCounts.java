package vn.edu.uit.nearby.nearby_backend.transaction;

/**
 * COMPLETED transactions of one user per role (dictionary {@code user_trade_stats};
 * FR-RP-08 needs the total).
 */
public record CompletedCounts(long asBuyer, long asSeller) {

	public long total() {
		return asBuyer + asSeller;
	}

}
