package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code evidence_images} (plan D9): an evidence photo from its upload URL to the report
 * or dispute it supports. Not in the data dictionary; the dictionary keeps only the
 * cleaned keys ({@code reports.evidence_keys}, {@code dispute_evidence.object_key}).
 */
@Repository
public class EvidenceImageStore {

	private static final String COLUMNS = """
			id, owner_id, original_key, object_key, processing_status, reject_reason, attached_to_type,
			attached_to_id, created_at""";

	private final JdbcClient jdbc;

	public EvidenceImageStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param status UPLOADING, READY or REJECTED
	 * @param attachedToType REPORT or DISPUTE once used
	 */
	public record EvidenceImageRow(UUID id, UUID ownerId, String originalKey, @Nullable String objectKey, String status,
			@Nullable String rejectReason, @Nullable String attachedToType, @Nullable UUID attachedToId,
			Instant createdAt) {

		public static final String UPLOADING = "UPLOADING";

		public static final String READY = "READY";

		public static final String REJECTED = "REJECTED";

		public boolean isProcessed() {
			return !UPLOADING.equals(status);
		}

		public boolean isReady() {
			return READY.equals(status);
		}

		public boolean isAttached() {
			return attachedToId != null;
		}

	}

	public void insertUploading(UUID id, UUID ownerId, String originalKey, Instant now) {
		jdbc.sql("""
				INSERT INTO evidence_images (id, owner_id, original_key, created_at)
				VALUES (:id, :owner, :key, :now)
				""")
			.param("id", id)
			.param("owner", ownerId)
			.param("key", originalKey)
			.param("now", Timestamp.from(now))
			.update();
	}

	public Optional<EvidenceImageRow> findById(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM evidence_images WHERE id = :id")
			.param("id", id)
			.query(EvidenceImageStore::rowOf)
			.optional();
	}

	public List<EvidenceImageRow> findAllById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("SELECT " + COLUMNS + " FROM evidence_images WHERE id IN (:ids)")
			.param("ids", ids)
			.query(EvidenceImageStore::rowOf)
			.list();
	}

	public void markReady(UUID id, String objectKey, Instant now) {
		jdbc.sql("""
				UPDATE evidence_images SET processing_status = 'READY', object_key = :key, processed_at = :now
				WHERE id = :id AND processing_status = 'UPLOADING'
				""").param("id", id).param("key", objectKey).param("now", Timestamp.from(now)).update();
	}

	public void markRejected(UUID id, String reason, Instant now) {
		jdbc.sql("""
				UPDATE evidence_images SET processing_status = 'REJECTED', reject_reason = :reason, processed_at = :now
				WHERE id = :id AND processing_status = 'UPLOADING'
				""").param("id", id).param("reason", reason).param("now", Timestamp.from(now)).update();
	}

	/**
	 * @return how many of the images were attached now; already attached ones are left as
	 * they are
	 */
	public int attach(Collection<UUID> ids, String targetType, UUID targetId) {
		if (ids.isEmpty()) {
			return 0;
		}
		return jdbc.sql("""
				UPDATE evidence_images SET attached_to_type = :type, attached_to_id = :target
				WHERE id IN (:ids) AND attached_to_id IS NULL AND processing_status = 'READY'
				""").param("ids", ids).param("type", targetType).param("target", targetId).update();
	}

	/**
	 * The orphan job: images never attached and older than {@code before}.
	 */
	public List<EvidenceImageRow> findOrphansBefore(Instant before, int limit) {
		return jdbc
			.sql("SELECT " + COLUMNS + " FROM evidence_images WHERE attached_to_id IS NULL AND created_at < :before"
					+ " ORDER BY created_at LIMIT :limit")
			.param("before", Timestamp.from(before))
			.param("limit", limit)
			.query(EvidenceImageStore::rowOf)
			.list();
	}

	public void delete(UUID id) {
		jdbc.sql("DELETE FROM evidence_images WHERE id = :id AND attached_to_id IS NULL").param("id", id).update();
	}

	private static EvidenceImageRow rowOf(ResultSet rs, int row) throws SQLException {
		return new EvidenceImageRow(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class),
				rs.getString("original_key"), rs.getString("object_key"), rs.getString("processing_status"),
				rs.getString("reject_reason"), rs.getString("attached_to_type"),
				rs.getObject("attached_to_id", UUID.class), rs.getTimestamp("created_at").toInstant());
	}

}
