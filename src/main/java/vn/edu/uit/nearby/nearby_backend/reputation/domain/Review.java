package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.BatchSize;
import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * A review of the partner after a COMPLETED transaction (SRS 3.7, {@code reviews}). Its
 * states follow {@code tab:sm-review}: submitted PENDING with {@code publish_at} =
 * creation + {@code review.publish_delay_days}; edited only while PENDING (FR-RP-04);
 * PUBLISHED when the partner reviews or {@code publish_at} passes; HIDDEN by a moderator
 * (FR-RP-11), terminal.
 */
@Getter
@Entity
@Table(name = "reviews")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Review {

	public static final int MAX_HIDDEN_REASON_CHARS = 200;

	@Id
	private UUID id;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(name = "reviewer_id", nullable = false, updatable = false)
	private UUID reviewerId;

	@Column(name = "reviewee_id", nullable = false, updatable = false)
	private UUID revieweeId;

	@Enumerated(EnumType.STRING)
	@Column(name = "reviewer_role", nullable = false, updatable = false)
	private TradeSide reviewerRole;

	@Column(nullable = false)
	private short stars;

	@Column(name = "would_trade_again", nullable = false)
	private boolean wouldTradeAgain;

	private @Nullable String comment;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ReviewStatus status;

	@Column(name = "c_factor", nullable = false, updatable = false)
	private BigDecimal cFactor;

	@Column(name = "gps_confirmed", nullable = false, updatable = false)
	private boolean gpsConfirmed;

	@Column(name = "auto_confirmed", nullable = false, updatable = false)
	private boolean autoConfirmed;

	@Column(name = "transaction_completed_at", nullable = false, updatable = false)
	private Instant transactionCompletedAt;

	@Column(name = "publish_at", nullable = false)
	private Instant publishAt;

	@Column(name = "published_at")
	private @Nullable Instant publishedAt;

	@Column(name = "hidden_at")
	private @Nullable Instant hiddenAt;

	@Column(name = "hidden_reason")
	private @Nullable String hiddenReason;

	@ManyToMany(fetch = FetchType.LAZY)
	@BatchSize(size = 50)
	@JoinTable(name = "review_tag_selections", joinColumns = @JoinColumn(name = "review_id"),
			inverseJoinColumns = @JoinColumn(name = "tag_id"))
	private Set<ReviewTag> tags = new HashSet<>();

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	private Review(ReviewedTrade trade, ReviewContent content, Instant now, ReviewTimings timings) {
		this.id = UUID.randomUUID();
		this.transactionId = trade.transactionId();
		this.reviewerId = trade.reviewerId();
		this.revieweeId = trade.revieweeId();
		this.reviewerRole = trade.reviewerSide();
		this.cFactor = trade.cFactor();
		this.gpsConfirmed = trade.gpsConfirmed();
		this.autoConfirmed = trade.autoConfirmed();
		this.transactionCompletedAt = truncated(trade.completedAt());
		this.status = ReviewStatus.PENDING;
		this.createdAt = truncated(now);
		this.updatedAt = this.createdAt;
		this.publishAt = this.createdAt.plus(timings.publishDelay());
		write(content);
	}

	/**
	 * FR-RP-02, FR-RP-03: a new review is PENDING in R1.
	 */
	public static Review submit(ReviewedTrade trade, ReviewContent content, Instant now, ReviewTimings timings) {
		return new Review(trade, content, now, timings);
	}

	/**
	 * FR-RP-04 ({@code tab:sm-review} PENDING → PENDING).
	 * @throws ConflictException {@code VERSION_CONFLICT} for a stale version,
	 * {@code INVALID_REVIEW_STATE} once the review left PENDING
	 */
	public void edit(ReviewContent content, long expectedVersion, Instant now) {
		if (version != expectedVersion) {
			throw new ConflictException(ErrorCodes.VERSION_CONFLICT,
					"The review was changed by another request; reload and retry.", Map.of("currentVersion", version));
		}
		if (!status.isEditable()) {
			throw new ConflictException(ErrorCodes.INVALID_REVIEW_STATE,
					"Only a review that is not yet published can be edited.", Map.of("status", status.name()));
		}
		write(content);
		updatedAt = truncated(now);
	}

	/**
	 * UC-SY-04 ({@code tab:sm-review} PENDING → PUBLISHED).
	 * @return false when the review is not PENDING, so a repeated publication changes
	 * nothing
	 */
	public boolean publish(Instant now) {
		if (!status.canPublish()) {
			return false;
		}
		status = ReviewStatus.PUBLISHED;
		publishedAt = truncated(now);
		updatedAt = publishedAt;
		return true;
	}

	public boolean isDueForPublicationAt(Instant now) {
		return status.canPublish() && !publishAt.isAfter(now);
	}

	/**
	 * FR-RP-11 ({@code tab:sm-review} → HIDDEN).
	 * @return false when already HIDDEN
	 */
	public boolean hide(String reason, Instant now) {
		if (!status.canHide()) {
			return false;
		}
		status = ReviewStatus.HIDDEN;
		hiddenAt = truncated(now);
		hiddenReason = reason.length() > MAX_HIDDEN_REASON_CHARS ? reason.substring(0, MAX_HIDDEN_REASON_CHARS)
				: reason;
		updatedAt = hiddenAt;
		return true;
	}

	public boolean isPublished() {
		return status == ReviewStatus.PUBLISHED;
	}

	public StarRating starRating() {
		return new StarRating(stars);
	}

	/**
	 * The tags in catalogue order.
	 */
	public List<ReviewTag> sortedTags() {
		return tags.stream().sorted(Comparator.comparingInt(ReviewTag::getSortOrder)).toList();
	}

	private void write(ReviewContent content) {
		this.stars = (short) content.stars().value();
		this.wouldTradeAgain = content.wouldTradeAgain();
		this.comment = content.comment().text();
		this.tags.clear();
		this.tags.addAll(content.tags());
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

}
