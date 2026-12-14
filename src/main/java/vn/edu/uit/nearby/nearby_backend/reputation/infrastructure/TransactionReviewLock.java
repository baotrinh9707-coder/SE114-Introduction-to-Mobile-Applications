package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Serialises the two reviews of one transaction until commit, so a second submission sees
 * the first (409 {@code REVIEW_EXISTS}) and the partner's review is published with it
 * (UC-RV-01 A1) even when both parties press "Gửi" at the same moment.
 */
@Component
public class TransactionReviewLock {

	private final JdbcClient jdbc;

	TransactionReviewLock(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void lock(UUID transactionId) {
		long key = transactionId.getMostSignificantBits() ^ transactionId.getLeastSignificantBits();
		jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", key).query((rs, row) -> 1).single();
	}

}
