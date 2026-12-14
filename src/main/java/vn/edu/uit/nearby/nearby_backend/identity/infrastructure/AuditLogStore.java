package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Plain SQL access to the append-only {@code audit_log} (FR-AD-03): rows are inserted and
 * read, never updated; only {@link #purgeOlderThan} deletes, inside the retention job's
 * transaction (plan D12).
 */
@Repository
public class AuditLogStore {

	private static final String COLUMNS = "id, created_at, actor_id, actor_roles, action, target_type, target_id, "
			+ "before::text AS before, after::text AS after, reason, host(ip) AS ip, user_agent, request_id";

	private final JdbcClient jdbc;

	AuditLogStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void append(AuditRow row) {
		jdbc.sql("""
				INSERT INTO audit_log (created_at, actor_id, actor_roles, action, target_type, target_id, before, after,
				                       reason, ip, user_agent, request_id)
				VALUES (:createdAt, :actorId, :actorRoles, :action, :targetType, :targetId, CAST(:before AS jsonb),
				        CAST(:after AS jsonb), :reason, CAST(:ip AS inet), :userAgent, :requestId)
				""")
			.param("createdAt", Timestamp.from(row.createdAt()))
			.param("actorId", row.actorId())
			.param("actorRoles", row.actorRoles())
			.param("action", row.action())
			.param("targetType", row.targetType())
			.param("targetId", row.targetId())
			.param("before", row.before())
			.param("after", row.after())
			.param("reason", row.reason())
			.param("ip", row.ip())
			.param("userAgent", row.userAgent())
			.param("requestId", row.requestId())
			.update();
	}

	/**
	 * Newest first, rows strictly after the cursor position when one is given.
	 */
	public List<AuditRow> page(AuditLogFilter filter, @Nullable AuditPosition after, int limit) {
		List<String> conditions = new ArrayList<>();
		Map<String, Object> params = new LinkedHashMap<>();
		addCondition(conditions, params, "actor_id = :actorId", "actorId", filter.actorId());
		addCondition(conditions, params, "action = :action", "action", filter.action());
		addCondition(conditions, params, "target_type = :targetType", "targetType", filter.targetType());
		addCondition(conditions, params, "target_id = :targetId", "targetId", filter.targetId());
		addCondition(conditions, params, "created_at >= :from", "from", timestamp(filter.from()));
		addCondition(conditions, params, "created_at < :to", "to", timestamp(filter.to()));
		if (after != null) {
			conditions.add("(created_at, id) < (:cursorAt, :cursorId)");
			params.put("cursorAt", Timestamp.from(after.createdAt()));
			params.put("cursorId", after.id());
		}
		String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
		params.put("limit", limit);
		return jdbc
			.sql("SELECT " + COLUMNS + " FROM audit_log" + where + " ORDER BY created_at DESC, id DESC LIMIT :limit")
			.params(params)
			.query(AuditLogStore::row)
			.list();
	}

	public Optional<String> latestReason(String targetType, String targetId, Collection<String> actions) {
		return jdbc.sql("""
				SELECT reason FROM audit_log
				WHERE target_type = :targetType AND target_id = :targetId AND action IN (:actions)
				ORDER BY created_at DESC, id DESC LIMIT 1
				""")
			.param("targetType", targetType)
			.param("targetId", targetId)
			.param("actions", actions)
			.query(String.class)
			.optional();
	}

	/**
	 * Deletes rows created before {@code cutoff}. Must run inside a transaction: the
	 * append-only trigger lets a DELETE through only after {@code SET LOCAL
	 * nearby.audit_purge = 'on'} in the same transaction.
	 * @return the number of rows deleted
	 */
	public int purgeOlderThan(Instant cutoff) {
		jdbc.sql("SELECT set_config('nearby.audit_purge', 'on', true)").query(String.class).single();
		return jdbc.sql("DELETE FROM audit_log WHERE created_at < :cutoff")
			.param("cutoff", Timestamp.from(cutoff))
			.update();
	}

	private static void addCondition(List<String> conditions, Map<String, Object> params, String condition, String name,
			@Nullable Object value) {
		if (value != null) {
			conditions.add(condition);
			params.put(name, value);
		}
	}

	private static @Nullable Timestamp timestamp(@Nullable Instant instant) {
		return instant == null ? null : Timestamp.from(instant);
	}

	private static AuditRow row(ResultSet rs, int rowNum) throws SQLException {
		return new AuditRow(rs.getLong("id"), rs.getTimestamp("created_at").toInstant(),
				rs.getObject("actor_id", UUID.class), rs.getString("actor_roles"), rs.getString("action"),
				rs.getString("target_type"), rs.getString("target_id"), rs.getString("before"), rs.getString("after"),
				rs.getString("reason"), rs.getString("ip"), rs.getString("user_agent"), rs.getString("request_id"));
	}

	/**
	 * The sort position of a row: newest first by time, then by id.
	 */
	public record AuditPosition(Instant createdAt, long id) {

	}

}
