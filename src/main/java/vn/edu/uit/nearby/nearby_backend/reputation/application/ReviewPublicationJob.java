package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * UC-SY-04 every 15 minutes (FR-RP-04): a PENDING review whose {@code publish_at} passed
 * is published, so a single review appears after 3 days + at most 15 minutes.
 */
@Component
public class ReviewPublicationJob {

	static final String EVERY_15_MINUTES = "0 */15 * * * *";

	static final String VIETNAM_ZONE = "Asia/Ho_Chi_Minh";

	private final ReviewRepository reviews;

	private final ReviewPublisher publisher;

	private final RowByRow rows;

	private final Clock clock;

	ReviewPublicationJob(ReviewRepository reviews, ReviewPublisher publisher, RowByRow rows, Clock clock) {
		this.reviews = reviews;
		this.publisher = publisher;
		this.rows = rows;
		this.clock = clock;
	}

	@Scheduled(cron = EVERY_15_MINUTES, zone = VIETNAM_ZONE)
	@SchedulerLock(name = "reputation.ReviewPublicationJob.run")
	@Transactional
	public void run() {
		runAt(clock.instant());
	}

	/**
	 * @return how many reviews were published
	 */
	public int runAt(Instant now) {
		return rows.forEachDue(batch -> reviews.findIdsDueForPublication(now, PageRequest.of(0, batch)),
				id -> publishOne(id, now));
	}

	private boolean publishOne(UUID id, Instant now) {
		Review review = reviews.findLockedById(id).orElse(null);
		return review != null && review.isDueForPublicationAt(now) && publisher.publish(review, now);
	}

}
