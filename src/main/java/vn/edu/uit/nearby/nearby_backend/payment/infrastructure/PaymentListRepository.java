package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * The ids of one page, newest first: the user's payment history (FR-PM-10, A25) and the
 * Finance lists (W08).
 */
@Repository
public class PaymentListRepository {

	private final JdbcClient jdbc;

	PaymentListRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param asPayer true for the payments the user made, false for those made to the
	 * user, null for both
	 */
	public List<UUID> pageOfUser(UUID userId, @Nullable Boolean asPayer, @Nullable Cursor cursor, int limit) {
		String side = asPayer == null ? "(payer_id = :userId OR payee_id = :userId)"
				: asPayer ? "payer_id = :userId" : "payee_id = :userId";
		return page("payments", side, cursor, limit).param("userId", userId).query(UUID.class).list();
	}

	public List<UUID> pageOfAll(String table, @Nullable String status, @Nullable Cursor cursor, int limit) {
		if (!"payments".equals(table) && !"refunds".equals(table)) {
			throw new IllegalArgumentException("Unknown table " + table);
		}
		JdbcClient.StatementSpec statement = page(table, status == null ? "TRUE" : "status = :status", cursor, limit);
		if (status != null) {
			statement = statement.param("status", status);
		}
		return statement.query(UUID.class).list();
	}

	private JdbcClient.StatementSpec page(String table, String filter, @Nullable Cursor cursor, int limit) {
		String sql = "SELECT id FROM " + table + " WHERE " + filter
				+ (cursor == null ? "" : " AND (created_at, id) < (:cursorAt, :cursorId)")
				+ " ORDER BY created_at DESC, id DESC LIMIT :limit";
		JdbcClient.StatementSpec statement = jdbc.sql(sql).param("limit", limit);
		if (cursor != null) {
			statement = statement.param("cursorAt", Timestamp.from(cursor.createdAt())).param("cursorId", cursor.id());
		}
		return statement;
	}

}
