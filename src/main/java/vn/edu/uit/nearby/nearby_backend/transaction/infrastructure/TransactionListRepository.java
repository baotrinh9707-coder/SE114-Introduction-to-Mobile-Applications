package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;

/**
 * FR-TX-14 buy and sell history: the ids of one page, newest first.
 */
@Repository
public class TransactionListRepository {

	private final JdbcClient jdbc;

	TransactionListRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param role BUYER or SELLER, or null for both sides
	 * @param statuses the statuses to show, empty for all
	 */
	public List<UUID> pageOf(UUID userId, @Nullable TradeRole role, Collection<TransactionStatus> statuses,
			@Nullable Cursor cursor, int limit) {
		StringBuilder sql = new StringBuilder("SELECT id FROM transactions WHERE ");
		if (role == TradeRole.BUYER) {
			sql.append("buyer_id = :userId");
		}
		else if (role == TradeRole.SELLER) {
			sql.append("seller_id = :userId");
		}
		else {
			sql.append("(buyer_id = :userId OR seller_id = :userId)");
		}
		if (!statuses.isEmpty()) {
			sql.append(" AND status IN (:statuses)");
		}
		if (cursor != null) {
			sql.append(" AND (created_at, id) < (:cursorAt, :cursorId)");
		}
		sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit");
		JdbcClient.StatementSpec statement = jdbc.sql(sql.toString()).param("userId", userId).param("limit", limit);
		if (!statuses.isEmpty()) {
			statement = statement.param("statuses", statuses.stream().map(Enum::name).toList());
		}
		if (cursor != null) {
			statement = statement.param("cursorAt", Timestamp.from(cursor.createdAt())).param("cursorId", cursor.id());
		}
		return statement.query(UUID.class).list();
	}

}
