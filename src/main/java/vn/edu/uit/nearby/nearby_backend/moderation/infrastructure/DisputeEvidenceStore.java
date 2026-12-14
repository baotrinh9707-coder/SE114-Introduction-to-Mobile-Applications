package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code dispute_evidence}: text and photos the parties or the moderator add to a dispute
 * (FR-MD-07 "bằng chứng"). Rows are never changed.
 */
@Repository
public class DisputeEvidenceStore {

	private final JdbcClient jdbc;

	public DisputeEvidenceStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param kind TEXT or IMAGE
	 * @param objectKey the cleaned image of an IMAGE item
	 */
	public record EvidenceItem(UUID id, UUID disputeId, UUID submittedBy, String kind, @Nullable String text,
			@Nullable String objectKey, Instant createdAt) {

	}

	public void insert(EvidenceItem item) {
		jdbc.sql("""
				INSERT INTO dispute_evidence (id, dispute_id, submitted_by, kind, text, object_key, created_at)
				VALUES (:id, :dispute, :by, :kind, :text, :key, :at)
				""")
			.param("id", item.id())
			.param("dispute", item.disputeId())
			.param("by", item.submittedBy())
			.param("kind", item.kind())
			.param("text", item.text())
			.param("key", item.objectKey())
			.param("at", Timestamp.from(item.createdAt()))
			.update();
	}

	public List<EvidenceItem> ofDispute(UUID disputeId) {
		return jdbc.sql("""
				SELECT id, dispute_id, submitted_by, kind, text, object_key, created_at
				FROM dispute_evidence WHERE dispute_id = :dispute ORDER BY created_at, id
				""").param("dispute", disputeId).query(DisputeEvidenceStore::rowOf).list();
	}

	private static EvidenceItem rowOf(ResultSet rs, int row) throws SQLException {
		return new EvidenceItem(rs.getObject("id", UUID.class), rs.getObject("dispute_id", UUID.class),
				rs.getObject("submitted_by", UUID.class), rs.getString("kind"), rs.getString("text"),
				rs.getString("object_key"), rs.getTimestamp("created_at").toInstant());
	}

}
