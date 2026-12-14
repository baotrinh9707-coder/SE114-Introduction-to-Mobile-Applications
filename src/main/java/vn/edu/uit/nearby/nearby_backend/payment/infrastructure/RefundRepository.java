package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.payment.domain.Refund;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM Refund r WHERE r.id = :id")
	Optional<Refund> findLockedById(@Param("id") UUID id);

	Optional<Refund> findByPaymentId(UUID paymentId);

	/**
	 * FR-PM-08 retries: REFUND_PENDING refunds whose next attempt is due.
	 */
	@Query("""
			SELECT r.id FROM Refund r
			WHERE r.status = vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.REFUND_PENDING
			  AND r.nextRetryAt <= :now
			ORDER BY r.nextRetryAt""")
	List<UUID> findDueIds(@Param("now") Instant now);

}
