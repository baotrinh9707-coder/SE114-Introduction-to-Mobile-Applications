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

import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Sanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionStatus;

public interface SanctionRepository extends JpaRepository<Sanction, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT s FROM Sanction s WHERE s.id = :id")
	Optional<Sanction> findLockedById(@Param("id") UUID id);

	List<Sanction> findByUserIdOrderByCreatedAtDesc(UUID userId);

	/**
	 * Plan R8: the one ACTIVE suspension or ban of a user.
	 */
	@Query("""
			SELECT s FROM Sanction s
			WHERE s.userId = :userId
			  AND s.status = vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionStatus.ACTIVE
			  AND s.type <> vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType.WARNING""")
	Optional<Sanction> findActiveAccountSanction(@Param("userId") UUID userId);

	/**
	 * The expiry job: ACTIVE suspensions whose end has come.
	 */
	@Query("""
			SELECT s.id FROM Sanction s
			WHERE s.status = vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionStatus.ACTIVE
			  AND s.endsAt <= :now
			ORDER BY s.endsAt, s.id""")
	List<UUID> findIdsDueToExpire(@Param("now") Instant now, Pageable page);

	/**
	 * W06: newest first.
	 */
	@Query("""
			SELECT s FROM Sanction s
			WHERE (:status IS NULL OR s.status = :status)
			  AND (:userId IS NULL OR s.userId = :userId)
			  AND (s.createdAt < :beforeAt OR (s.createdAt = :beforeAt AND s.id < :beforeId))
			ORDER BY s.createdAt DESC, s.id DESC""")
	List<Sanction> findPage(@Param("status") SanctionStatus status, @Param("userId") UUID userId,
			@Param("beforeAt") Instant beforeAt, @Param("beforeId") UUID beforeId, Pageable page);

}
