package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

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

import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Penalty;

public interface PenaltyRepository extends JpaRepository<Penalty, UUID> {

	Optional<Penalty> findByKindAndSourceId(PenaltyKind kind, UUID sourceId);

	List<Penalty> findByTransactionIdAndKind(UUID transactionId, PenaltyKind kind);

	List<Penalty> findByTransactionId(UUID transactionId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Penalty p WHERE p.id = :id")
	Optional<Penalty> findLockedById(@Param("id") UUID id);

	/**
	 * Plan D3: PENDING late cancellations whose dispute window ended.
	 */
	@Query("""
			SELECT p.id FROM Penalty p
			WHERE p.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.PenaltyStatus.PENDING
			  AND p.effectiveAt <= :now
			ORDER BY p.effectiveAt, p.id""")
	List<UUID> findIdsDueForActivation(@Param("now") Instant now, Pageable page);

	/**
	 * FR-RP-07 inputs: APPLIED penalties of the user per kind, without those of a
	 * transaction frozen by an open dispute (reading S14).
	 */
	@Query("""
			SELECT p.kind AS kind, count(p) AS count FROM Penalty p
			WHERE p.userId = :userId
			  AND p.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.PenaltyStatus.APPLIED
			  AND (p.transactionId IS NULL OR NOT EXISTS (SELECT h FROM ReputationHold h
			       WHERE h.transactionId = p.transactionId AND h.releasedAt IS NULL))
			GROUP BY p.kind""")
	List<KindCount> countCountedByKind(@Param("userId") UUID userId);

	interface KindCount {

		PenaltyKind getKind();

		long getCount();

	}

}
