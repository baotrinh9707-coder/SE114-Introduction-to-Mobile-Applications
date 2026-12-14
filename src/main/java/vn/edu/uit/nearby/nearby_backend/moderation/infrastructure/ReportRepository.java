package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.Report;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;

public interface ReportRepository extends JpaRepository<Report, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM Report r WHERE r.id = :id")
	Optional<Report> findLockedById(@Param("id") UUID id);

	/**
	 * FR-MD-01 daily limit: the reporter's reports since {@code since}.
	 */
	@Query("SELECT r.createdAt FROM Report r WHERE r.reporterId = :reporterId AND r.createdAt > :since")
	List<Instant> findCreatedAtOfReporterSince(@Param("reporterId") UUID reporterId, @Param("since") Instant since);

	/**
	 * FR-MD-01 duplicates: the reporter's latest report of the target, any status.
	 */
	@Query("""
			SELECT max(r.createdAt) FROM Report r
			WHERE r.reporterId = :reporterId AND r.targetType = :targetType AND r.targetId = :targetId""")
	Optional<Instant> findLatestOfReporterOnTarget(@Param("reporterId") UUID reporterId,
			@Param("targetType") ReportTargetType targetType, @Param("targetId") String targetId);

	/**
	 * W03, UC-AD-02 step 1: oldest first, so nothing waits forever; keyset after
	 * ({@code afterAt}, {@code afterId}).
	 */
	@Query("""
			SELECT r FROM Report r
			WHERE (:status IS NULL OR r.status = :status)
			  AND (:targetType IS NULL OR r.targetType = :targetType)
			  AND (:reasonId IS NULL OR r.reasonId = :reasonId)
			  AND (:assignedTo IS NULL OR r.assignedTo = :assignedTo)
			  AND (r.createdAt > :afterAt OR (r.createdAt = :afterAt AND r.id > :afterId))
			ORDER BY r.createdAt, r.id""")
	List<Report> findQueuePage(@Param("status") ReportStatus status, @Param("targetType") ReportTargetType targetType,
			@Param("reasonId") Short reasonId, @Param("assignedTo") UUID assignedTo, @Param("afterAt") Instant afterAt,
			@Param("afterId") UUID afterId, Pageable page);

	/**
	 * The reporter's own reports, newest first (A34 "báo cáo của tôi").
	 */
	@Query("""
			SELECT r FROM Report r WHERE r.reporterId = :reporterId
			  AND (r.createdAt < :beforeAt OR (r.createdAt = :beforeAt AND r.id < :beforeId))
			ORDER BY r.createdAt DESC, r.id DESC""")
	List<Report> findOfReporter(@Param("reporterId") UUID reporterId, @Param("beforeAt") Instant beforeAt,
			@Param("beforeId") UUID beforeId, Pageable page);

	List<Report> findByTargetTypeAndTargetIdOrderByCreatedAtDesc(ReportTargetType targetType, String targetId,
			Pageable page);

	List<Report> findByTargetUserIdOrderByCreatedAtDesc(UUID targetUserId, Pageable page);

	List<Report> findByReporterIdOrderByCreatedAtDesc(UUID reporterId, Pageable page);

	/**
	 * Plan R6: OPEN reports whose target was deleted.
	 */
	@Query("""
			SELECT r.id FROM Report r
			WHERE r.status = vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus.OPEN
			  AND r.targetType = :targetType AND r.targetId = :targetId""")
	List<UUID> findOpenIdsOnTarget(@Param("targetType") ReportTargetType targetType,
			@Param("targetId") String targetId);

	/**
	 * Plan R6: OPEN reports about a deleted account or its content.
	 */
	@Query("""
			SELECT r.id FROM Report r
			WHERE r.status = vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus.OPEN
			  AND r.targetUserId = :userId""")
	List<UUID> findOpenIdsAboutUser(@Param("userId") UUID userId);

	long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

}
