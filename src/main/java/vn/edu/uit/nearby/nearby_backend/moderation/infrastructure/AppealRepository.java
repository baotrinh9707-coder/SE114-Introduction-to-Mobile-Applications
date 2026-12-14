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

import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Appeal;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealStatus;

public interface AppealRepository extends JpaRepository<Appeal, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT a FROM Appeal a WHERE a.id = :id")
	Optional<Appeal> findLockedById(@Param("id") UUID id);

	Optional<Appeal> findBySanctionId(UUID sanctionId);

	/**
	 * W06: oldest first.
	 */
	@Query("""
			SELECT a FROM Appeal a
			WHERE (:status IS NULL OR a.status = :status)
			  AND (a.createdAt > :afterAt OR (a.createdAt = :afterAt AND a.id > :afterId))
			ORDER BY a.createdAt, a.id""")
	List<Appeal> findPage(@Param("status") AppealStatus status, @Param("afterAt") Instant afterAt,
			@Param("afterId") UUID afterId, Pageable page);

}
