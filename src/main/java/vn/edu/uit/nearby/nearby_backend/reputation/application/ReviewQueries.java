package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummary;
import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewTag;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewWindow;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TradeSide;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.UserTradeStats;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewTagRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.UserTradeStatsRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * The read side of the reviews: the tag catalogue (A26 step 4), the review screen A26
 * (UC-RV-01 steps 1-2), the public list on A11 (FR-RP-05) and the owner's trust panel A31
 * (FR-ID-12). Negative tags appear only in the catalogue and, aggregated, to the owner
 * (FR-RP-05, reading S9).
 */
@Service
@Transactional(readOnly = true)
public class ReviewQueries {

	static final String DELETED_USER_NAME = "Người dùng đã xoá";

	private static final int DISPLAY_SCALE = 1;

	private final ReviewRepository reviews;

	private final ReviewTagRepository tags;

	private final UserTradeStatsRepository stats;

	private final TransactionLookup transactions;

	private final ListingLookup listings;

	private final UserSummaries users;

	private final ReputationParameters parameters;

	private final Clock clock;

	ReviewQueries(ReviewRepository reviews, ReviewTagRepository tags, UserTradeStatsRepository stats,
			TransactionLookup transactions, ListingLookup listings, UserSummaries users,
			ReputationParameters parameters, Clock clock) {
		this.reviews = reviews;
		this.tags = tags;
		this.stats = stats;
		this.transactions = transactions;
		this.listings = listings;
		this.users = users;
		this.parameters = parameters;
		this.clock = clock;
	}

	public List<ReviewTagView> activeTags() {
		return tags.findByActiveTrueOrderBySortOrder().stream().map(ReviewTagView::of).toList();
	}

	/**
	 * A26 and the A22 entry (UC-RV-01 steps 1-2, A4). The partner's review is shown only
	 * once both reviews are PUBLISHED (FR-RP-04, reading S8), and without its negative
	 * tags (FR-RP-05).
	 */
	public ReviewContextView context(UUID userId, UUID transactionId) {
		TransactionSnapshot transaction = transactions.find(transactionId)
			.filter(found -> found.isParty(userId))
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.TRANSACTION_NOT_FOUND,
					"No such transaction of yours."));
		TradeSide mySide = transaction.buyerId().equals(userId) ? TradeSide.BUYER : TradeSide.SELLER;
		UUID partnerId = mySide == TradeSide.BUYER ? transaction.sellerId() : transaction.buyerId();
		Optional<Review> mine = reviews.findByTransactionIdAndReviewerId(transactionId, userId);
		Optional<Review> partners = reviews.findByTransactionIdAndReviewerId(transactionId, partnerId);
		Instant now = clock.instant();
		@Nullable ReviewWindow window = transaction.isCompleted() && transaction.completedAt() != null
				? new ReviewWindow(transaction.completedAt(), parameters.reviewTimings().window()) : null;
		boolean canReview = window != null && window.isOpenAt(now) && mine.isEmpty();
		boolean bothPublished = mine.filter(Review::isPublished).isPresent()
				&& partners.filter(Review::isPublished).isPresent();
		return new ReviewContextView(transactionId, transaction.status(), mySide.name(), userView(partnerId),
				transaction.listingId(), listingTitle(transaction.listingId()), transaction.completedAt(),
				window == null ? null : window.closesAt(), window == null ? 0 : window.daysLeftAt(now), canReview,
				mine.map(MyReviewView::of).orElse(null),
				bothPublished ? partners.map(PartnerReviewView::of).orElse(null) : null);
	}

	/**
	 * A11 (FR-RP-05, UC-AC-11): PUBLISHED reviews about the user, newest first, with the
	 * positive tags only.
	 */
	public CursorPage<PublicReviewView> publicReviews(UUID userId, @Nullable String cursor, @Nullable Integer limit) {
		int size = CursorPage.clampLimit(limit);
		PageRequest page = PageRequest.of(0, size + 1);
		List<Review> fetched = Cursor.decode(cursor)
			.map(after -> reviews.findPublishedAboutAfter(userId, after.createdAt(), after.id(), page))
			.orElseGet(() -> reviews.findPublishedAbout(userId, page));
		Map<UUID, UserSummary> reviewers = users
			.summariesOf(fetched.stream().map(Review::getReviewerId).collect(Collectors.toSet()));
		return CursorPage.of(fetched, size, review -> new Cursor(review.getPublishedAt(), review.getId()))
			.map(review -> PublicReviewView.of(review, reviewerView(review.getReviewerId(), reviewers)));
	}

	/**
	 * A31 (FR-ID-12, FR-RP-05 reading S9): the owner's score, tier, counts and how often
	 * each negative tag was given, never linked to a review.
	 */
	public ReputationPanelView ownReputation(UUID userId) {
		Optional<UserTradeStats> copy = stats.findById(userId);
		BigDecimal score = copy.map(UserTradeStats::getCurrentScore).orElseGet(parameters::baselineScore);
		String tier = copy.map(found -> found.getCurrentTier().name()).orElse("NEW");
		List<NegativeTagCount> negatives = reviews.countNegativeTagsAbout(userId)
			.stream()
			.map(count -> new NegativeTagCount(count.getCode(), count.getLabel(), count.getCount()))
			.toList();
		return new ReputationPanelView(score.setScale(DISPLAY_SCALE, RoundingMode.HALF_UP), tier,
				reviews.countPublishedAbout(userId), transactions.completedCount(userId),
				copy.map(UserTradeStats::getResponseRate).orElse(null), negatives);
	}

	private String listingTitle(UUID listingId) {
		return listings.find(listingId).map(ListingSnapshot::title).orElse("");
	}

	private ReviewUserView userView(UUID userId) {
		return reviewerView(userId, users.summariesOf(Set.of(userId)));
	}

	private static ReviewUserView reviewerView(UUID userId, Map<UUID, UserSummary> summaries) {
		UserSummary summary = summaries.get(userId);
		if (summary == null) {
			return new ReviewUserView(userId, DELETED_USER_NAME, null);
		}
		return new ReviewUserView(userId, summary.displayName(), summary.avatarUrl());
	}

	/**
	 * A catalogue tag (A26 step 4).
	 *
	 * @param polarity POSITIVE or NEGATIVE: positive for 4-5 stars, negative for 1-2,
	 * both for 3
	 * @param appliesTo BUYER, SELLER or BOTH: the role of the reviewed partner
	 */
	public record ReviewTagView(String code, String label, String polarity, String appliesTo) {

		static ReviewTagView of(ReviewTag tag) {
			return new ReviewTagView(tag.getCode(), tag.getLabel(), tag.getPolarity().name(),
					tag.getAppliesTo().name());
		}

	}

	public record ReviewUserView(UUID id, String displayName, @Nullable String avatarUrl) {
	}

	/**
	 * The caller's own review: every chosen tag, also negative ones.
	 *
	 * @param status PENDING until the partner reviews or {@code publishAt}; then
	 * PUBLISHED
	 * @param version send it back to edit while PENDING
	 */
	public record MyReviewView(UUID id, UUID transactionId, int stars, List<ReviewTagView> tags,
			boolean wouldTradeAgain, @Nullable String comment, String status, Instant createdAt, Instant publishAt,
			@Nullable Instant publishedAt, long version) {

		public static MyReviewView of(Review review) {
			return new MyReviewView(review.getId(), review.getTransactionId(), review.getStars(),
					review.sortedTags().stream().map(ReviewTagView::of).toList(), review.isWouldTradeAgain(),
					review.getComment(), review.getStatus().name(), review.getCreatedAt(), review.getPublishAt(),
					review.getPublishedAt(), review.getVersion());
		}

	}

	/**
	 * The partner's review about the caller once both are PUBLISHED: positive tags only.
	 */
	public record PartnerReviewView(int stars, List<ReviewTagView> positiveTags, @Nullable String comment,
			@Nullable Instant publishedAt) {

		static PartnerReviewView of(Review review) {
			return new PartnerReviewView(review.getStars(), positiveTagsOf(review), review.getComment(),
					review.getPublishedAt());
		}

	}

	/**
	 * A26.
	 *
	 * @param myRole BUYER or SELLER
	 * @param closesAt null before COMPLETED
	 * @param daysLeft whole days left, a started day counted; 0 when closed or not
	 * COMPLETED
	 * @param canReview COMPLETED, window open, no review of the caller yet
	 * @param partnerReview only when both reviews are PUBLISHED
	 */
	public record ReviewContextView(UUID transactionId, String transactionStatus, String myRole, ReviewUserView partner,
			UUID listingId, String listingTitle, @Nullable Instant completedAt, @Nullable Instant closesAt,
			long daysLeft, boolean canReview, @Nullable MyReviewView myReview,
			@Nullable PartnerReviewView partnerReview) {
	}

	/**
	 * One review on A11.
	 *
	 * @param reviewerRole the reviewer's side in that transaction, BUYER or SELLER
	 */
	public record PublicReviewView(UUID id, ReviewUserView reviewer, String reviewerRole, int stars,
			List<ReviewTagView> positiveTags, @Nullable String comment, Instant publishedAt) {

		static PublicReviewView of(Review review, ReviewUserView reviewer) {
			return new PublicReviewView(review.getId(), reviewer, review.getReviewerRole().name(), review.getStars(),
					positiveTagsOf(review), review.getComment(), review.getPublishedAt());
		}

	}

	public record NegativeTagCount(String code, String label, long count) {
	}

	/**
	 * A31 trust panel.
	 *
	 * @param score R with one decimal
	 * @param responseRate 0..1 from the nightly UC-SY-17 run; null without data ("—")
	 * @param negativeFeedback how often each negative tag was given in PUBLISHED reviews
	 */
	public record ReputationPanelView(BigDecimal score, String tier, long reviewCount, long completedCount,
			@Nullable BigDecimal responseRate, List<NegativeTagCount> negativeFeedback) {
	}

	private static List<ReviewTagView> positiveTagsOf(Review review) {
		return review.sortedTags().stream().filter(ReviewTag::isPositive).map(ReviewTagView::of).toList();
	}

}
