package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

	/**
	 * The row locked FOR UPDATE: every transition reads it this way, so two commands on
	 * the same transaction run one after the other (FR-TX-13).
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT t FROM Transaction t WHERE t.id = :id")
	Optional<Transaction> findLockedById(@Param("id") UUID id);

	@Query("SELECT t.listingId FROM Transaction t WHERE t.id = :id")
	Optional<UUID> findListingId(@Param("id") UUID id);

	/**
	 * The listing's transactions in the given states, locked in id order, so concurrent
	 * commands on one listing queue instead of deadlocking (FR-TX-06).
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT t FROM Transaction t WHERE t.listingId = :listingId AND t.status IN :statuses ORDER BY t.id")
	List<Transaction> findLockedByListing(@Param("listingId") UUID listingId,
			@Param("statuses") Collection<TransactionStatus> statuses);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			SELECT t FROM Transaction t
			WHERE (t.buyerId = :userId OR t.sellerId = :userId) AND t.status IN :statuses
			ORDER BY t.id""")
	List<Transaction> findLockedByParty(@Param("userId") UUID userId,
			@Param("statuses") Collection<TransactionStatus> statuses);

	@Query("""
			SELECT t FROM Transaction t
			WHERE t.listingId = :listingId AND t.buyerId = :buyerId AND t.status IN :statuses""")
	Optional<Transaction> findByListingAndBuyer(@Param("listingId") UUID listingId, @Param("buyerId") UUID buyerId,
			@Param("statuses") Collection<TransactionStatus> statuses);

	/**
	 * UC-SY-02: ids of open transactions past their deadline and not on hold; each is
	 * then locked and changed in its own short database transaction.
	 */
	@Query(value = """
			SELECT id FROM transactions
			WHERE status IN ('OFFERED', 'ACCEPTED') AND expires_at <= :now AND NOT on_hold
			ORDER BY expires_at LIMIT :batch""", nativeQuery = true)
	List<UUID> findIdsDueForExpiry(@Param("now") Instant now, @Param("batch") int batch);

	/**
	 * UC-SY-03: ids of ACCEPTED transactions with one confirmation whose 72 hours passed.
	 */
	@Query(value = """
			SELECT id FROM transactions
			WHERE status = 'ACCEPTED' AND auto_complete_at <= :now AND NOT on_hold
			ORDER BY auto_complete_at LIMIT :batch""", nativeQuery = true)
	List<UUID> findIdsDueForAutoComplete(@Param("now") Instant now, @Param("batch") int batch);

	@Query("SELECT t.id FROM Transaction t WHERE t.listingId = :listingId AND t.status IN :statuses ORDER BY t.createdAt")
	List<UUID> findIdsByListing(@Param("listingId") UUID listingId,
			@Param("statuses") Collection<TransactionStatus> statuses);

	@Query("""
			SELECT count(t) FROM Transaction t
			WHERE (t.buyerId = :userId OR t.sellerId = :userId) AND t.status = :status""")
	long countByPartyAndStatus(@Param("userId") UUID userId, @Param("status") TransactionStatus status);

	boolean existsBySellerIdAndStatus(UUID sellerId, TransactionStatus status);

	long countByBuyerIdAndStatus(UUID buyerId, TransactionStatus status);

	long countBySellerIdAndStatus(UUID sellerId, TransactionStatus status);

	@Query("""
			SELECT t.listingId AS listingId, count(t) AS offers FROM Transaction t
			WHERE t.listingId IN :listingIds AND t.status = vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus.OFFERED
			GROUP BY t.listingId""")
	List<OfferCount> countOffersByListing(@Param("listingIds") Collection<UUID> listingIds);

	@Query("""
			SELECT DISTINCT t.listingId FROM Transaction t
			WHERE t.sellerId = :sellerId AND t.status IN :statuses""")
	List<UUID> findListingIdsBySeller(@Param("sellerId") UUID sellerId,
			@Param("statuses") Collection<TransactionStatus> statuses);

	/**
	 * Open offers per listing for "Tin của tôi" (FR-LS-11).
	 */
	interface OfferCount {

		UUID getListingId();

		long getOffers();

	}

	@Query("SELECT t FROM Transaction t WHERE t.buyerId = :userId OR t.sellerId = :userId ORDER BY t.createdAt DESC, t.id DESC")
	List<Transaction> findRecentOfParty(@Param("userId") UUID userId, Pageable page);

}
