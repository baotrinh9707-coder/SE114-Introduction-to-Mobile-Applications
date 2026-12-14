package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.time.Instant;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.reputation.ReviewPublished;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewRepository;

/**
 * UC-SY-04: PENDING → PUBLISHED with {@code ReviewPublished}, for the submission of the
 * partner (UC-RV-01 A1) and for the job.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class ReviewPublisher {

	private final ReviewRepository reviews;

	private final ApplicationEventPublisher events;

	ReviewPublisher(ReviewRepository reviews, ApplicationEventPublisher events) {
		this.reviews = reviews;
		this.events = events;
	}

	/**
	 * @return false when the review was not PENDING
	 */
	boolean publish(Review review, Instant now) {
		if (!review.publish(now)) {
			return false;
		}
		reviews.save(review);
		events.publishEvent(new ReviewPublished(review.getId(), review.getTransactionId(), review.getReviewerId(),
				review.getRevieweeId(), review.getPublishedAt()));
		return true;
	}

}
