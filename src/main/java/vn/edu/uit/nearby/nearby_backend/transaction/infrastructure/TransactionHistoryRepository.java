package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;

/**
 * The append-only {@code transaction_status_history} (FR-TX-13, integrity rules 4.3).
 */
@Repository
public class TransactionHistoryRepository {

	private final JdbcClient jdbc;

	TransactionHistoryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void append(UUID transactionId, HistoryEntry entry, @Nullable UUID idempotencyKey, Instant at) {
		jdbc.sql("""
				INSERT INTO transaction_status_history
				    (transaction_id, from_status, to_status, action, price, actor_id, actor_type, reason,
				     idempotency_key, created_at)
				VALUES (:transactionId, :from, :to, :action, :price, :actorId, :actorType, :reason, :key, :at)""")
			.param("transactionId", transactionId)
			.param("from", entry.from() == null ? null : entry.from().name())
			.param("to", entry.to().name())
			.param("action", entry.action().name())
			.param("price", entry.price())
			.param("actorId", entry.actor().id())
			.param("actorType", entry.actor().type().name())
			.param("reason", entry.reason())
			.param("key", idempotencyKey)
			.param("at", Timestamp.from(at))
			.update();
	}

	public List<StoredHistory> historyOf(UUID transactionId) {
		return jdbc.sql("""
				SELECT from_status, to_status, action, price, actor_id, actor_type, reason, created_at
				FROM transaction_status_history WHERE transaction_id = :id ORDER BY id""")
			.param("id", transactionId)
			.query((rs, row) -> new StoredHistory(rs.getString("from_status"), rs.getString("to_status"),
					rs.getString("action"), rs.getObject("price", Long.class), rs.getObject("actor_id", UUID.class),
					rs.getString("actor_type"), rs.getString("reason"), rs.getTimestamp("created_at").toInstant()))
			.list();
	}

	/**
	 * One stored row of the timeline (A22).
	 */
	public record StoredHistory(@Nullable String fromStatus, String toStatus, String action, @Nullable Long price,
			@Nullable UUID actorId, String actorType, @Nullable String reason, Instant createdAt) {

	}

}
