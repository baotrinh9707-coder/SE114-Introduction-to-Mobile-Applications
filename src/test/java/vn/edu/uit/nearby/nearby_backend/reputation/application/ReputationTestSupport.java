package vn.edu.uit.nearby.nearby_backend.reputation.application;

import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.transaction.application.CompletionService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.OfferService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TradeTestSupport;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;

/**
 * Real COMPLETED transactions (through the transaction services, with the identity and
 * area checks mocked) and readers of the reputation tables for the integration tests.
 */
public abstract class ReputationTestSupport extends TradeTestSupport {

	public static final Duration ASYNC = Duration.ofSeconds(10);

	@Autowired
	protected OfferService offers;

	@Autowired
	protected CompletionService completion;

	@Autowired
	protected ApplicationEventPublisher publisher;

	@Autowired
	protected TransactionTemplate transaction;

	protected UUID acceptedTransaction(UUID buyer, UUID seller) {
		Transaction offer = offers.offer(buyer, activeListing(seller), PRICE, null, null);
		return offers.accept(seller, offer.getId(), null, null).getId();
	}

	protected UUID completedTransaction(UUID buyer, UUID seller) {
		UUID id = acceptedTransaction(buyer, seller);
		completion.confirm(seller, TradeRole.SELLER, id, null, null);
		completion.confirm(buyer, TradeRole.BUYER, id, null, null);
		return id;
	}

	protected void moveCompletion(UUID transactionId, Duration back) {
		jdbc.sql("UPDATE transactions SET completed_at = completed_at - make_interval(secs => :secs) WHERE id = :id")
			.param("secs", back.toSeconds())
			.param("id", transactionId)
			.update();
	}

	protected void markAutoConfirmed(UUID transactionId) {
		jdbc.sql("UPDATE transactions SET auto_confirmed = true WHERE id = :id").param("id", transactionId).update();
	}

	protected void publish(Object event) {
		transaction.executeWithoutResult(status -> publisher.publishEvent(event));
	}

	protected long snapshotCount(UUID userId) {
		return jdbc.sql("SELECT count(*) FROM reputation_snapshots WHERE user_id = :u")
			.param("u", userId)
			.query(Long.class)
			.single();
	}

	protected void awaitSnapshots(UUID userId, long count) {
		await().atMost(ASYNC).until(() -> snapshotCount(userId) >= count);
	}

	protected BigDecimal currentScore(UUID userId) {
		return jdbc.sql("SELECT current_score FROM user_trade_stats WHERE user_id = :u")
			.param("u", userId)
			.query(BigDecimal.class)
			.optional()
			.orElse(null);
	}

	protected String currentTier(UUID userId) {
		return jdbc.sql("SELECT current_tier FROM user_trade_stats WHERE user_id = :u")
			.param("u", userId)
			.query(String.class)
			.single();
	}

	protected List<String> reviewStatuses(UUID transactionId) {
		return jdbc.sql("SELECT status FROM reviews WHERE transaction_id = :t ORDER BY created_at")
			.param("t", transactionId)
			.query(String.class)
			.list();
	}

	protected void awaitScore(UUID userId, String expected) {
		await().atMost(ASYNC).until(() -> {
			BigDecimal score = currentScore(userId);
			return score != null && score.compareTo(new BigDecimal(expected)) == 0;
		});
	}

}
