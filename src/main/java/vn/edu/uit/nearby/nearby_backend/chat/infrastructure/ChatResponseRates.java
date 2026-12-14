package vn.edu.uit.nearby.nearby_backend.chat.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.reputation.ResponseRates;

/**
 * FR-ID-12 / FR-RP-10 from chat's tables (register RP-W5, reading in reputation-plan
 * S22): the first non-system message of a conversation is sent by one member to the
 * other; it counts as answered when the other member sends a non-system message within 24
 * hours after it. Only conversations with a message since {@code from} are scanned.
 */
@Component
class ChatResponseRates implements ResponseRates {

	private static final String SQL = """
			WITH firsts AS (
			    SELECT DISTINCT ON (m.conversation_id) m.conversation_id, m.sender_id, m.created_at
			    FROM messages m
			    JOIN conversations c ON c.id = m.conversation_id
			    WHERE c.last_message_at >= :from AND m.type <> 'SYSTEM'
			    ORDER BY m.conversation_id, m.created_at, m.id
			), received AS (
			    SELECT f.conversation_id, f.created_at,
			           CASE WHEN f.sender_id = c.buyer_id THEN c.seller_id ELSE c.buyer_id END AS recipient_id
			    FROM firsts f
			    JOIN conversations c ON c.id = f.conversation_id
			    WHERE f.created_at >= :from AND f.created_at < :to
			)
			SELECT r.recipient_id AS user_id,
			       count(*) AS received,
			       count(*) FILTER (WHERE EXISTS (
			           SELECT 1 FROM messages a
			           WHERE a.conversation_id = r.conversation_id AND a.sender_id = r.recipient_id
			             AND a.type <> 'SYSTEM' AND a.created_at > r.created_at
			             AND a.created_at <= r.created_at + interval '24 hours')) AS answered
			FROM received r
			GROUP BY r.recipient_id
			""";

	private final JdbcClient jdbc;

	ChatResponseRates(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	@Transactional(readOnly = true)
	public List<FirstMessageReplies> firstMessageReplies(Instant from, Instant to) {
		return jdbc.sql(SQL)
			.param("from", Timestamp.from(from))
			.param("to", Timestamp.from(to))
			.query((rs, row) -> new FirstMessageReplies(rs.getObject("user_id", java.util.UUID.class),
					rs.getInt("received"), rs.getInt("answered")))
			.list();
	}

}
