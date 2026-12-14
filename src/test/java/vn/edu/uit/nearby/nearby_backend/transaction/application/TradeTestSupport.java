package vn.edu.uit.nearby.nearby_backend.transaction.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import vn.edu.uit.nearby.nearby_backend.areaverification.InteractionRange;
import vn.edu.uit.nearby.nearby_backend.identity.AccountStanding;
import vn.edu.uit.nearby.nearby_backend.identity.TradingGate;
import vn.edu.uit.nearby.nearby_backend.identity.UserBlocks;
import vn.edu.uit.nearby.nearby_backend.transaction.ChatPartners;

/**
 * Listing rows and permissive upstream checks for the transaction integration tests.
 */
public abstract class TradeTestSupport {

	protected static final long PRICE = 500_000;

	private static final String POINT = "POINT(106.7009 10.7769)";

	@Autowired
	protected JdbcClient jdbc;

	@Autowired
	protected TradingGate tradingGate;

	@Autowired
	protected InteractionRange range;

	@Autowired
	protected UserBlocks blocks;

	@Autowired
	protected AccountStanding standing;

	@Autowired
	protected ChatPartners chatPartners;

	protected void allowEverything() {
		reset(tradingGate, range, blocks, standing, chatPartners);
		when(range.isWithinRange(any(), any())).thenReturn(true);
		when(range.allowsNewContacts(any())).thenReturn(true);
		when(standing.isActiveWithVerifiedPhone(any())).thenReturn(true);
		when(chatPartners.isChatPartner(any(), any())).thenReturn(true);
	}

	protected UUID activeListing(UUID sellerId) {
		return listing(sellerId, PRICE, true);
	}

	protected UUID listing(UUID sellerId, long price, boolean acceptOffers) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO listings (id, seller_id, category_id, area_id, title, condition, price, accept_offers,
				                      status, exact_location, public_location)
				VALUES (:id, :seller, (SELECT id FROM categories WHERE code = 'OTHER'), :area, 'Xe đạp', 'USED',
				        :price, :acceptOffers, 'ACTIVE', ST_GeogFromText(:point), ST_GeogFromText(:point))""")
			.param("id", id)
			.param("seller", sellerId)
			.param("area", UUID.randomUUID())
			.param("price", price)
			.param("acceptOffers", acceptOffers)
			.param("point", POINT)
			.update();
		return id;
	}

	protected String listingStatus(UUID listingId) {
		return jdbc.sql("SELECT status FROM listings WHERE id = :id")
			.param("id", listingId)
			.query(String.class)
			.single();
	}

	protected UUID reservedBy(UUID listingId) {
		return jdbc.sql("SELECT reserved_transaction_id FROM listings WHERE id = :id")
			.param("id", listingId)
			.query((rs, row) -> rs.getObject(1, UUID.class))
			.list()
			.getFirst();
	}

	protected String transactionStatus(UUID transactionId) {
		return jdbc.sql("SELECT status FROM transactions WHERE id = :id")
			.param("id", transactionId)
			.query(String.class)
			.single();
	}

	protected long historyRows(UUID transactionId, String action) {
		return jdbc.sql("SELECT count(*) FROM transaction_status_history WHERE transaction_id = :id AND action = :a")
			.param("id", transactionId)
			.param("a", action)
			.query(Long.class)
			.single();
	}

}
