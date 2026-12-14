package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Serialises the commands that change which transaction holds a listing (accept, reserve,
 * mark sold, listing reactions) with a PostgreSQL transaction-level advisory lock on the
 * listing id (DEC-TX-18). The lock ends with the database transaction.
 */
@Repository
public class ListingTradeLock {

	private static final String KEY = "hashtextextended(CAST(:listingId AS text), 0)";

	private final JdbcClient jdbc;

	ListingTradeLock(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Waits for the lock. For listeners and callers already inside a transaction.
	 */
	public void lock(UUID listingId) {
		jdbc.sql("SELECT pg_advisory_xact_lock(" + KEY + ")").param("listingId", listingId).query().singleRow();
	}

	/**
	 * @return false at once when another transaction holds the lock
	 */
	public boolean tryLock(UUID listingId) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(" + KEY + ")")
			.param("listingId", listingId)
			.query(Boolean.class)
			.single());
	}

}
