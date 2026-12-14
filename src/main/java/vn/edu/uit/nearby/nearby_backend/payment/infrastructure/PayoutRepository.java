package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.payment.domain.Payout;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus;

public interface PayoutRepository extends JpaRepository<Payout, UUID> {

	Optional<Payout> findByPaymentId(UUID paymentId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Payout p WHERE p.id = :id")
	Optional<Payout> findLockedById(@Param("id") UUID id);

	/**
	 * PENDING payouts due by {@code now}, locked in id order so two Finance users cannot
	 * put one payout in two batches.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			SELECT p FROM Payout p
			WHERE p.status = vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus.PENDING
			  AND p.scheduledAt <= :now
			ORDER BY p.id""")
	List<Payout> findLockedDuePending(@Param("now") Instant now);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Payout p WHERE p.batchRef = :batchRef ORDER BY p.id")
	List<Payout> findLockedByBatchRef(@Param("batchRef") String batchRef);

	List<Payout> findByBatchRefOrderById(String batchRef);

	String BATCH_TOTALS = """
			SELECT new vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutBatchTotals(
			    p.batchRef, p.batchedAt, count(p), sum(p.amount),
			    sum(CASE WHEN p.status = vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus.PROCESSING
			        THEN 1L ELSE 0L END),
			    sum(CASE WHEN p.status = vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus.PAID
			        THEN 1L ELSE 0L END),
			    sum(CASE WHEN p.status = vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus.FAILED
			        THEN 1L ELSE 0L END))
			FROM Payout p
			""";

	String NEWEST_BATCHES_FIRST = " GROUP BY p.batchRef, p.batchedAt ORDER BY p.batchedAt DESC, p.batchRef DESC";

	@Query(BATCH_TOTALS + "WHERE p.batchRef IS NOT NULL" + NEWEST_BATCHES_FIRST)
	List<PayoutBatchTotals> findBatchTotals(Pageable page);

	@Query(BATCH_TOTALS + """
			WHERE p.batchRef IS NOT NULL
			  AND (p.batchedAt < :batchedAt OR (p.batchedAt = :batchedAt AND p.batchRef < :batchRef))
			""" + NEWEST_BATCHES_FIRST)
	List<PayoutBatchTotals> findBatchTotalsAfter(@Param("batchedAt") Instant batchedAt,
			@Param("batchRef") String batchRef, Pageable page);

	List<Payout> findBySellerIdAndStatus(UUID sellerId, PayoutStatus status);

	@Query("SELECT count(p) FROM Payout p WHERE p.sellerId = :sellerId AND p.status IN :statuses")
	long countBySellerInStatus(@Param("sellerId") UUID sellerId, @Param("statuses") Collection<PayoutStatus> statuses);

}
