package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationSnapshot;

public interface ReputationSnapshotRepository extends JpaRepository<ReputationSnapshot, UUID> {

	/**
	 * The current score: the latest row (dictionary {@code reputation_snapshots}).
	 */
	Optional<ReputationSnapshot> findFirstByUserIdOrderByComputedAtDescIdDesc(UUID userId);

	boolean existsByUserIdAndTriggerEventId(UUID userId, UUID triggerEventId);

	long countByUserId(UUID userId);

}
