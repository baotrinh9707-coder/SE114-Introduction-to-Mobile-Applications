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

import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.Dispute;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;

public interface DisputeRepository extends JpaRepository<Dispute, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT d FROM Dispute d WHERE d.id = :id")
	Optional<Dispute> findLockedById(@Param("id") UUID id);

	/**
	 * Plan R11: an OPEN or IN_REVIEW dispute on the transaction (all types but REVIEW).
	 */
	@Query("""
			SELECT count(d) > 0 FROM Dispute d
			WHERE d.transactionId = :transactionId
			  AND d.type <> vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType.REVIEW
			  AND d.status IN (vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.OPEN,
			                   vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.IN_REVIEW)""")
	boolean existsOpenOnTransaction(@Param("transactionId") UUID transactionId);

	/**
	 * Plan R11: an OPEN or IN_REVIEW dispute on the review.
	 */
	@Query("""
			SELECT count(d) > 0 FROM Dispute d
			WHERE d.reviewId = :reviewId
			  AND d.status IN (vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.OPEN,
			                   vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.IN_REVIEW)""")
	boolean existsOpenOnReview(@Param("reviewId") UUID reviewId);

	/**
	 * A party's disputes, newest first (A35).
	 */
	@Query("""
			SELECT d FROM Dispute d
			WHERE (d.raisedBy = :userId OR d.againstUserId = :userId)
			  AND (d.createdAt < :beforeAt OR (d.createdAt = :beforeAt AND d.id < :beforeId))
			ORDER BY d.createdAt DESC, d.id DESC""")
	List<Dispute> findOfParty(@Param("userId") UUID userId, @Param("beforeAt") Instant beforeAt,
			@Param("beforeId") UUID beforeId, Pageable page);

	/**
	 * W07 (UC-AD-06 step 1 "theo loại và tuổi, PAYMENT có tiền giữ lên đầu", plan R30):
	 * rank 0 for an undecided PAYMENT dispute with a payment, rank 1 for the rest, then
	 * oldest first. {@code awaitingApproval} lists the proposals Finance must approve.
	 */
	@Query("""
			SELECT d FROM Dispute d
			WHERE (:status IS NULL OR d.status = :status)
			  AND (:type IS NULL OR d.type = :type)
			  AND (:awaitingApproval = false OR d.proposedBy IS NOT NULL)
			  AND (""" + QUEUE_RANK + """
			> :afterRank
			      OR (""" + QUEUE_RANK + """
			 = :afterRank
			           AND (d.createdAt > :afterAt OR (d.createdAt = :afterAt AND d.id > :afterId))))
			ORDER BY""" + " " + QUEUE_RANK + """
			, d.createdAt, d.id""")
	List<Dispute> findQueuePage(@Param("status") DisputeStatus status, @Param("type") DisputeType type,
			@Param("awaitingApproval") boolean awaitingApproval, @Param("afterRank") int afterRank,
			@Param("afterAt") Instant afterAt, @Param("afterId") UUID afterId, Pageable page);

	/**
	 * The W07 rank of a dispute: 0 when PAYMENT money is held for it, otherwise 1.
	 */
	String QUEUE_RANK = """
			(CASE WHEN d.type = vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType.PAYMENT
			            AND d.paymentId IS NOT NULL
			            AND d.status IN (vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.OPEN,
			                             vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.IN_REVIEW)
			      THEN 0 ELSE 1 END)""";

	@Query("SELECT " + QUEUE_RANK + " FROM Dispute d WHERE d.id = :id")
	Optional<Integer> queueRankOf(@Param("id") UUID id);

	@Query("""
			SELECT d FROM Dispute d WHERE d.raisedBy = :userId OR d.againstUserId = :userId
			ORDER BY d.createdAt DESC""")
	List<Dispute> findLatestOfParty(@Param("userId") UUID userId, Pageable page);

}
