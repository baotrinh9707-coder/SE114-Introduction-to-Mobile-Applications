package vn.edu.uit.nearby.nearby_backend.reputation.domain;

/**
 * COMPLETED transactions of a user per role (dictionary {@code user_trade_stats}).
 */
public record CompletedTrades(int asBuyer, int asSeller) {

	public static final CompletedTrades NONE = new CompletedTrades(0, 0);

	public int total() {
		return asBuyer + asSeller;
	}

}
