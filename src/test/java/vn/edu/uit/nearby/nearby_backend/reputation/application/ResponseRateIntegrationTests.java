package vn.edu.uit.nearby.nearby_backend.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import vn.edu.uit.nearby.nearby_backend.identity.ProfileReputation;
import vn.edu.uit.nearby.nearby_backend.identity.web.dto.ProfileReputationResponse;
import vn.edu.uit.nearby.nearby_backend.reputation.ResponseRates;
import vn.edu.uit.nearby.nearby_backend.reputation.ResponseRates.FirstMessageReplies;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ResponseRate;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * FR-ID-12 / FR-RP-10 acceptance "Giá trị khớp fixture tính tay" against PostgreSQL: the
 * chat SQL, the UC-SY-17 job and the profile read, on conversations whose expected result
 * is worked out below.
 */
@IntegrationTest
class ResponseRateIntegrationTests {

	/**
	 * 03:30 in Vietnam on 6 Dec 2026; the window is [2026-11-04T20:30Z,
	 * 2026-12-04T20:30Z).
	 */
	private static final Instant NOW = Instant.parse("2026-12-05T20:30:00Z");

	@Autowired
	List<ResponseRates> sources;

	@Autowired
	ResponseRateJob job;

	@Autowired
	List<ProfileReputation> profileReputations;

	@Autowired
	JdbcClient jdbc;

	private final UUID user = UUID.randomUUID();

	private final UUID otherSeller = UUID.randomUUID();

	private final UUID formerlyRated = UUID.randomUUID();

	private UUID conversation(UUID buyer, UUID seller) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO conversations (id, listing_id, buyer_id, seller_id, last_message_at, created_at, updated_at)
				VALUES (:id, :listing, :buyer, :seller, :last, :last, :last)
				""")
			.param("id", id)
			.param("listing", UUID.randomUUID())
			.param("buyer", buyer)
			.param("seller", seller)
			.param("last", Timestamp.from(NOW))
			.update();
		return id;
	}

	private void text(UUID conversation, UUID sender, Instant at) {
		jdbc.sql("""
				INSERT INTO messages (created_at, conversation_id, sender_id, type, body, client_msg_id)
				VALUES (:at, :conversation, :sender, 'TEXT', 'xin chào', :clientId)
				""")
			.param("at", Timestamp.from(at))
			.param("conversation", conversation)
			.param("sender", sender)
			.param("clientId", UUID.randomUUID())
			.update();
	}

	private void system(UUID conversation, Instant at) {
		jdbc.sql("""
				INSERT INTO messages (created_at, conversation_id, type, payload)
				VALUES (:at, :conversation, 'SYSTEM', '{"event":"OFFER_CREATED"}'::jsonb)
				""").param("at", Timestamp.from(at)).param("conversation", conversation).update();
	}

	private static Instant daysAgo(long days) {
		return NOW.minus(Duration.ofDays(days));
	}

	private @Nullable BigDecimal storedRate(UUID userId) {
		return jdbc.sql("SELECT response_rate FROM user_trade_stats WHERE user_id = :id")
			.param("id", userId)
			.query(BigDecimal.class)
			.optional()
			.orElse(null);
	}

	/**
	 * {@code user} as seller receives first messages in A, B, C, E, H (5) and answers A
	 * (+2 h), E (+23 h 59 min, after a system message that does not count) and H (exactly
	 * +24 h): 3 / 5 = 0.6000. D is the user's own first message (counts for otherSeller:
	 * 1 / 1). F (12 h ago) and G (32 days ago) are outside the window.
	 */
	@BeforeEach
	void fixture() {
		UUID a = conversation(UUID.randomUUID(), user);
		text(a, buyerOf(a), daysAgo(3));
		text(a, user, daysAgo(3).plus(Duration.ofHours(2)));

		UUID b = conversation(UUID.randomUUID(), user);
		text(b, buyerOf(b), daysAgo(5));
		text(b, user, daysAgo(5).plus(Duration.ofHours(25)));

		UUID c = conversation(UUID.randomUUID(), user);
		text(c, buyerOf(c), daysAgo(10));

		UUID d = conversation(user, otherSeller);
		text(d, user, daysAgo(4));
		text(d, otherSeller, daysAgo(4).plus(Duration.ofHours(1)));

		UUID e = conversation(UUID.randomUUID(), user);
		system(e, daysAgo(6));
		text(e, buyerOf(e), daysAgo(6).plus(Duration.ofMinutes(1)));
		text(e, user, daysAgo(6).plus(Duration.ofMinutes(1)).plus(Duration.ofHours(23).plusMinutes(59)));

		UUID f = conversation(UUID.randomUUID(), user);
		text(f, buyerOf(f), NOW.minus(Duration.ofHours(12)));

		UUID g = conversation(UUID.randomUUID(), user);
		text(g, buyerOf(g), daysAgo(32));
		text(g, user, daysAgo(32).plus(Duration.ofHours(1)));

		UUID h = conversation(UUID.randomUUID(), user);
		text(h, buyerOf(h), daysAgo(7));
		text(h, user, daysAgo(7).plus(ResponseRate.ANSWER_WITHIN));

		jdbc.sql("""
				INSERT INTO user_trade_stats (user_id, current_score, current_tier, response_rate, updated_at)
				VALUES (:id, 50, 'NEW', 0.1000, now())
				""").param("id", formerlyRated).update();
	}

	private UUID buyerOf(UUID conversation) {
		return jdbc.sql("SELECT buyer_id FROM conversations WHERE id = :id")
			.param("id", conversation)
			.query(UUID.class)
			.single();
	}

	@Test
	@DisplayName("FR-RP-10: chat counts first messages received and answered within 24 h, system messages ignored")
	void chatCounts() {
		List<FirstMessageReplies> replies = sources.getFirst()
			.firstMessageReplies(ResponseRate.windowStart(NOW), ResponseRate.windowEnd(NOW));

		assertThat(replies).filteredOn(r -> r.userId().equals(user))
			.containsExactly(new FirstMessageReplies(user, 5, 3));
		assertThat(replies).filteredOn(r -> r.userId().equals(otherSeller))
			.containsExactly(new FirstMessageReplies(otherSeller, 1, 1));
	}

	@Test
	@DisplayName("UC-SY-17: the job stores 0.6000 and 1.0000, creates the 50 / NEW row, clears a rate without data")
	void jobStoresRates() {
		job.runAt(NOW);

		assertThat(storedRate(user)).isEqualByComparingTo("0.6000");
		assertThat(storedRate(otherSeller)).isEqualByComparingTo("1.0000");
		assertThat(storedRate(formerlyRated)).isNull();
		assertThat(jdbc.sql("SELECT current_tier FROM user_trade_stats WHERE user_id = :id")
			.param("id", user)
			.query(String.class)
			.single()).isEqualTo("NEW");
	}

	@Test
	@DisplayName("FR-ID-12 / FR-ID-13: the owner's profile shows the rate, the public profile does not")
	void profiles() {
		job.runAt(NOW);

		var summary = profileReputations.getFirst().reputationOf(user);

		assertThat(summary.responseRate()).isEqualByComparingTo("0.6000");
		assertThat(ProfileReputationResponse.from(summary).responseRate()).isEqualByComparingTo("0.6000");
		assertThat(ProfileReputationResponse.publicOf(summary).responseRate()).isNull();
		assertThat(summary.score()).isEqualByComparingTo("50.0");
	}

}
