package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AccountStanding;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewSubmitted;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.CFactorRules;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewComment;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewContent;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewTag;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewWindow;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewedTrade;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.StarRating;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TagBand;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TradeSide;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewTagRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.TransactionReviewLock;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-RV-01 (FR-RP-02..04): submit a review of the partner and edit it while PENDING.
 */
@Service
public class ReviewService {

	private final ReviewRepository reviews;

	private final ReviewTagRepository tags;

	private final TransactionReviewLock reviewLock;

	private final TransactionLookup transactions;

	private final AccountStanding standing;

	private final ReviewPublisher publisher;

	private final ReputationParameters parameters;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ReviewService(ReviewRepository reviews, ReviewTagRepository tags, TransactionReviewLock reviewLock,
			TransactionLookup transactions, AccountStanding standing, ReviewPublisher publisher,
			ReputationParameters parameters, ApplicationEventPublisher events, Clock clock) {
		this.reviews = reviews;
		this.tags = tags;
		this.reviewLock = reviewLock;
		this.transactions = transactions;
		this.standing = standing;
		this.publisher = publisher;
		this.parameters = parameters;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * UC-RV-01 steps 7-9: account ACTIVE (S11) → a party (E4 404) → COMPLETED (E3 409) →
	 * window (E1 422) → first review (E2 409) → tags fit the stars and the role (E5 422)
	 * → PENDING with the c factor (S4) → {@code ReviewSubmitted} → when the partner
	 * already reviewed, both are published (A1, S7).
	 */
	@Transactional
	public Review submit(UUID reviewerId, UUID transactionId, ReviewDraft draft) {
		standing.requireActiveWithVerifiedPhone(reviewerId);
		Instant now = clock.instant();
		TransactionSnapshot transaction = partyTransaction(reviewerId, transactionId);
		requireCompleted(transaction);
		new ReviewWindow(transaction.completedAt(), parameters.reviewTimings().window()).requireOpenAt(now);
		reviewLock.lock(transactionId);
		reviews.findByTransactionIdAndReviewerId(transactionId, reviewerId).ifPresent(existing -> {
			throw new ConflictException(ErrorCodes.REVIEW_EXISTS, "You already reviewed this transaction.",
					Map.of("reviewId", existing.getId()));
		});
		TradeSide reviewerSide = transaction.buyerId().equals(reviewerId) ? TradeSide.BUYER : TradeSide.SELLER;
		UUID revieweeId = reviewerSide == TradeSide.BUYER ? transaction.sellerId() : transaction.buyerId();
		ReviewContent content = contentOf(draft, reviewerSide.other());
		ReviewedTrade trade = new ReviewedTrade(transactionId, reviewerId, revieweeId, reviewerSide,
				transaction.autoConfirmed(), false, transaction.completedAt(),
				cFactor(reviewerId, revieweeId, transaction, now));
		Review review = reviews.save(Review.submit(trade, content, now, parameters.reviewTimings()));
		events.publishEvent(new ReviewSubmitted(review.getId(), transactionId, reviewerId, revieweeId, now));
		reviews.findByTransactionIdAndReviewerId(transactionId, revieweeId)
			.filter(partnerReview -> partnerReview.getStatus() != ReviewStatus.HIDDEN)
			.ifPresent(partnerReview -> {
				publisher.publish(review, now);
				publisher.publish(partnerReview, now);
			});
		return withTags(review);
	}

	/**
	 * FR-RP-04 (plan D5): the author edits a PENDING review; same checks as the
	 * submission.
	 */
	@Transactional
	public Review edit(UUID reviewerId, UUID reviewId, ReviewDraft draft, long expectedVersion) {
		standing.requireActiveWithVerifiedPhone(reviewerId);
		Review review = reviews.findLockedById(reviewId)
			.filter(found -> found.getReviewerId().equals(reviewerId))
			.orElseThrow(ReviewService::reviewNotFound);
		review.edit(contentOf(draft, review.getReviewerRole().other()), expectedVersion, clock.instant());
		return withTags(reviews.save(review));
	}

	private TransactionSnapshot partyTransaction(UUID userId, UUID transactionId) {
		return transactions.find(transactionId)
			.filter(transaction -> transaction.isParty(userId))
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.TRANSACTION_NOT_FOUND,
					"No such transaction of yours."));
	}

	private static void requireCompleted(TransactionSnapshot transaction) {
		if (!transaction.isCompleted() || transaction.completedAt() == null) {
			throw new ConflictException(ErrorCodes.TX_STATE_CONFLICT, "Only a COMPLETED transaction can be reviewed.",
					Map.of("status", transaction.status()));
		}
	}

	private ReviewContent contentOf(ReviewDraft draft, TradeSide reviewee) {
		StarRating stars = new StarRating(draft.stars());
		ReviewComment comment = new ReviewComment(draft.comment());
		Map<String, ReviewTag> catalogue = draft.tagCodes().isEmpty() ? Map.of()
				: tags.findByCodeIn(draft.tagCodes())
					.stream()
					.collect(Collectors.toMap(ReviewTag::getCode, Function.identity()));
		return new ReviewContent(stars, TagBand.select(draft.tagCodes(), catalogue, stars, reviewee),
				draft.wouldTradeAgain(), comment);
	}

	private BigDecimal cFactor(UUID reviewerId, UUID revieweeId, TransactionSnapshot transaction, Instant now) {
		CFactorRules rules = parameters.cFactorRules();
		boolean samePair = reviews.existsRecentReviewOfSamePair(reviewerId, revieweeId, transaction.id(),
				now.minus(rules.samePairWindow()));
		return rules.factorFor(false, transaction.autoConfirmed(), samePair);
	}

	/**
	 * The result leaves the transaction (no open session in view), so its tags are loaded
	 * here.
	 */
	private static Review withTags(Review review) {
		Hibernate.initialize(review.getTags());
		return review;
	}

	static ResourceNotFoundException reviewNotFound() {
		return new ResourceNotFoundException(ErrorCodes.REVIEW_NOT_FOUND, "No such review of yours.");
	}

}
