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

import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;

public interface ReviewRepository extends JpaRepository<Review, UUID> {

	Optional<Review> findByTransactionIdAndReviewerId(UUID transactionId, UUID reviewerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM Review r WHERE r.id = :id")
	Optional<Review> findLockedById(@Param("id") UUID id);

	/**
	 * UC-SY-04: PENDING reviews whose {@code publish_at} passed, oldest first.
	 */
	@Query("""
			SELECT r.id FROM Review r
			WHERE r.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.PENDING
			  AND r.publishAt <= :now
			ORDER BY r.publishAt, r.id""")
	List<UUID> findIdsDueForPublication(@Param("now") Instant now, Pageable page);

	/**
	 * FR-RP-06 same pair (reading S4): the reviewer already reviewed the reviewee in
	 * another transaction since {@code since}, and that review is not hidden.
	 */
	@Query("""
			SELECT count(r) > 0 FROM Review r
			WHERE r.reviewerId = :reviewerId AND r.revieweeId = :revieweeId AND r.transactionId <> :transactionId
			  AND r.createdAt >= :since
			  AND r.status <> vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.HIDDEN""")
	boolean existsRecentReviewOfSamePair(@Param("reviewerId") UUID reviewerId, @Param("revieweeId") UUID revieweeId,
			@Param("transactionId") UUID transactionId, @Param("since") Instant since);

	/**
	 * FR-RP-07 inputs: PUBLISHED reviews about the user whose transaction is not frozen
	 * by an open dispute (reading S14).
	 */
	@Query("""
			SELECT r FROM Review r
			WHERE r.revieweeId = :userId
			  AND r.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.PUBLISHED
			  AND NOT EXISTS (SELECT h FROM ReputationHold h
			                  WHERE h.transactionId = r.transactionId AND h.releasedAt IS NULL)""")
	List<Review> findCountedReviewsAbout(@Param("userId") UUID userId);

	@Query("""
			SELECT count(r) FROM Review r
			WHERE r.revieweeId = :userId
			  AND r.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.PUBLISHED""")
	long countPublishedAbout(@Param("userId") UUID userId);

	/**
	 * A11, newest first (FR-RP-05).
	 */
	@Query("""
			SELECT r FROM Review r
			WHERE r.revieweeId = :userId
			  AND r.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.PUBLISHED
			ORDER BY r.publishedAt DESC, r.id DESC""")
	List<Review> findPublishedAbout(@Param("userId") UUID userId, Pageable page);

	@Query("""
			SELECT r FROM Review r
			WHERE r.revieweeId = :userId
			  AND r.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.PUBLISHED
			  AND (r.publishedAt < :publishedAt OR (r.publishedAt = :publishedAt AND r.id < :id))
			ORDER BY r.publishedAt DESC, r.id DESC""")
	List<Review> findPublishedAboutAfter(@Param("userId") UUID userId, @Param("publishedAt") Instant publishedAt,
			@Param("id") UUID id, Pageable page);

	/**
	 * FR-RP-05 (reading S9): how often each negative tag appears in the user's PUBLISHED
	 * reviews, never linked to a review or reviewer.
	 */
	@Query("""
			SELECT t.code AS code, t.label AS label, count(r) AS count
			FROM Review r JOIN r.tags t
			WHERE r.revieweeId = :userId
			  AND r.status = vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus.PUBLISHED
			  AND t.polarity = vn.edu.uit.nearby.nearby_backend.reputation.domain.TagPolarity.NEGATIVE
			GROUP BY t.code, t.label, t.sortOrder
			ORDER BY t.sortOrder""")
	List<TagCount> countNegativeTagsAbout(@Param("userId") UUID userId);

	interface TagCount {

		String getCode();

		String getLabel();

		long getCount();

	}

}
