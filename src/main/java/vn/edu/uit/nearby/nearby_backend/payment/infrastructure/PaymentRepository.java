package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

	/**
	 * The row locked FOR UPDATE: the callback, the status query and the listeners all
	 * change a payment this way, so a success seen twice at the same moment is applied
	 * once.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Payment p WHERE p.id = :id")
	Optional<Payment> findLockedById(@Param("id") UUID id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Payment p WHERE p.gatewayOrderId = :orderId")
	Optional<Payment> findLockedByGatewayOrderId(@Param("orderId") String orderId);

	/**
	 * The id only, so the caller locks the row and reads its current state.
	 */
	@Query("""
			SELECT p.id FROM Payment p
			WHERE p.transactionId = :transactionId AND p.status IN :statuses""")
	Optional<UUID> findIdByTransactionInStatus(@Param("transactionId") UUID transactionId,
			@Param("statuses") Collection<PaymentStatus> statuses);

	Optional<Payment> findFirstByTransactionIdOrderByCreatedAtDesc(UUID transactionId);

	List<Payment> findByTransactionIdOrderByCreatedAtDesc(UUID transactionId);

	/**
	 * FP6: PENDING payments created before {@code createdBefore} and not queried since
	 * {@code queriedBefore}.
	 */
	@Query("""
			SELECT p.id FROM Payment p
			WHERE p.status = vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.PENDING
			  AND p.createdAt <= :createdBefore
			  AND (p.lastStatusQueryAt IS NULL OR p.lastStatusQueryAt <= :queriedBefore)
			ORDER BY p.createdAt""")
	List<UUID> findPendingIdsDueForQuery(@Param("createdBefore") Instant createdBefore,
			@Param("queriedBefore") Instant queriedBefore);

	@Query("SELECT p.id FROM Payment p WHERE p.status = :status ORDER BY p.createdAt")
	List<UUID> findIdsByStatus(@Param("status") PaymentStatus status);

	@Query("""
			SELECT count(p) FROM Payment p
			WHERE (p.payerId = :userId OR p.payeeId = :userId) AND p.status IN :statuses""")
	long countByPartyInStatus(@Param("userId") UUID userId, @Param("statuses") Collection<PaymentStatus> statuses);

}
