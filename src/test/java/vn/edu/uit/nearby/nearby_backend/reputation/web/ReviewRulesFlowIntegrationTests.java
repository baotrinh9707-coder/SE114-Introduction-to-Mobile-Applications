package vn.edu.uit.nearby.nearby_backend.reputation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReputationTestSupport;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * W11-C: review rules checked through the HTTP flow the Android app uses. Each trade is
 * made with the transaction API (offer, accept, both confirmations) before the review API
 * is called, so the two modules are tested together. Covers self-review, repeated reviews
 * and reviews in the wrong state.
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
@DisplayName("W11-C review rules over the trade flow")
class ReviewRulesFlowIntegrationTests extends ReputationTestSupport {

	private static final String TRADES = "/api/v1/transactions";

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	TokenService tokens;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Nested
	@DisplayName("Self-review")
	class SelfReview {

		@Test
		@DisplayName("a seller cannot open a trade on their own listing, so there is nothing to review")
		void noTradeWithOneself() throws Exception {
			send(seller, post(TRADES), Map.of("listingId", activeListing(seller), "price", 450_000), null)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("SELF_ACTION_NOT_ALLOWED"));
		}

		@Test
		@DisplayName("the reviewee is always the partner: each side's review names the other person")
		void revieweeIsThePartner() throws Exception {
			String id = completedTrade();
			reviewBy(buyer, id).andExpect(status().isCreated());
			reviewBy(seller, id).andExpect(status().isCreated());

			assertThat(revieweeOf(id, buyer)).isEqualTo(seller);
			assertThat(revieweeOf(id, seller)).isEqualTo(buyer);
		}

		@Test
		@DisplayName("the database refuses a review row whose reviewer is also the reviewee")
		void databaseRefusesSelfReview() {
			assertThatThrownBy(() -> jdbc.sql("""
					INSERT INTO reviews (id, transaction_id, reviewer_id, reviewee_id, reviewer_role, stars,
					                     would_trade_again, status, transaction_completed_at, publish_at)
					VALUES (:id, :tx, :user, :user, 'BUYER', 5, true, 'PENDING', now(), now())
					""").param("id", UUID.randomUUID()).param("tx", UUID.randomUUID()).param("user", buyer).update())
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("reviews_not_self_chk");
		}

	}

	@Nested
	@DisplayName("Repeated reviews")
	class Repeated {

		@Test
		@DisplayName("each side reviews once: a second review is 409 REVIEW_EXISTS, and two reviews publish both")
		void oneReviewPerSide() throws Exception {
			String id = completedTrade();
			String first = read(reviewBy(buyer, id).andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PENDING"))).at("/id").asString();

			reviewBy(buyer, id).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("REVIEW_EXISTS"))
				.andExpect(jsonPath("$.reviewId").value(first));

			reviewBy(seller, id).andExpect(status().isCreated());
			reviewBy(seller, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_EXISTS"));

			assertThat(reviewStatuses(UUID.fromString(id))).containsExactly("PUBLISHED", "PUBLISHED");
		}

		@Test
		@DisplayName("a retry after a lost response with the same Idempotency-Key returns the same review")
		void retryAfterLostResponse() throws Exception {
			String id = completedTrade();
			String key = UUID.randomUUID().toString();
			String first = read(send(buyer, post(reviewsOf(id)), review(5), key).andExpect(status().isCreated()))
				.at("/id")
				.asString();
			send(buyer, post(reviewsOf(id)), review(5), key).andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(first));
			assertThat(reviewStatuses(UUID.fromString(id))).hasSize(1);
		}

		@Test
		@DisplayName("a published review can no longer be edited: 409 INVALID_REVIEW_STATE")
		void noEditAfterPublishing() throws Exception {
			String id = completedTrade();
			JsonNode mine = read(reviewBy(buyer, id).andExpect(status().isCreated()));
			reviewBy(seller, id).andExpect(status().isCreated());

			Map<String, Object> edit = new HashMap<>(review(2));
			// Publishing bumps the version, so send the current one to reach the state
			// check.
			edit.put("version",
					jdbc.sql("SELECT version FROM reviews WHERE id = :id")
						.param("id", UUID.fromString(mine.at("/id").asString()))
						.query(Long.class)
						.single());
			send(buyer, patch("/api/v1/reviews/" + mine.at("/id").asString()), edit, null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_REVIEW_STATE"));
		}

	}

	@Nested
	@DisplayName("Wrong state")
	class WrongState {

		@Test
		@DisplayName("OFFERED, ACCEPTED and one confirmation are not COMPLETED: 409 TX_STATE_CONFLICT each time")
		void onlyAfterBothConfirm() throws Exception {
			String id = offer();
			reviewBy(buyer, id).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));

			long version = accept(id);
			reviewBy(buyer, id).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));

			send(seller, post(TRADES + "/{id}/confirm-handover", id), Map.of("version", version), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("ACCEPTED"));
			reviewBy(seller, id).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));

			send(buyer, post(TRADES + "/{id}/confirm-receipt", id), Map.of("version", version + 1), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("COMPLETED"));
			reviewBy(seller, id).andExpect(status().isCreated());
			reviewBy(buyer, id).andExpect(status().isCreated());
		}

		@Test
		@DisplayName("CANCELLED and REJECTED trades cannot be reviewed")
		void endedWithoutATrade() throws Exception {
			String cancelled = offer();
			long version = accept(cancelled);
			send(buyer, post(TRADES + "/{id}/cancel", cancelled),
					Map.of("version", version, "reasonCode", "CHANGED_MIND"), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("CANCELLED"));
			reviewBy(buyer, cancelled).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));
			reviewBy(seller, cancelled).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));

			String rejected = offer();
			send(seller, post(TRADES + "/{id}/reject", rejected), Map.of("version", 0, "reason", "Không bán nữa"), null)
				.andExpect(status().isOk());
			reviewBy(buyer, rejected).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));
		}

		@Test
		@DisplayName("someone outside the trade gets 404, and the review form shows nothing to them")
		void outsider() throws Exception {
			String id = completedTrade();
			UUID stranger = UUID.randomUUID();
			reviewBy(stranger, id).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
			mvc.perform(as(stranger, get(TRADES + "/" + id + "/review"))).andExpect(status().isNotFound());
			assertThat(reviewStatuses(UUID.fromString(id))).isEmpty();
		}

	}

	private String offer() throws Exception {
		return read(send(buyer, post(TRADES), Map.of("listingId", activeListing(seller), "price", 450_000), null)
			.andExpect(status().isCreated())).at("/summary/id").asString();
	}

	/** Accepts the offer and returns the transaction version after it. */
	private long accept(String id) throws Exception {
		return read(
				send(seller, post(TRADES + "/{id}/accept", id), Map.of("version", 0), null).andExpect(status().isOk()))
			.at("/version")
			.asLong();
	}

	private String completedTrade() throws Exception {
		String id = offer();
		long version = accept(id);
		send(seller, post(TRADES + "/{id}/confirm-handover", id), Map.of("version", version), null)
			.andExpect(status().isOk());
		send(buyer, post(TRADES + "/{id}/confirm-receipt", id), Map.of("version", version + 1), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.status").value("COMPLETED"));
		return id;
	}

	private ResultActions reviewBy(UUID user, String transactionId) throws Exception {
		return send(user, post(reviewsOf(transactionId)), review(5), null);
	}

	private UUID revieweeOf(String transactionId, UUID reviewer) {
		return jdbc.sql("SELECT reviewee_id FROM reviews WHERE transaction_id = :t AND reviewer_id = :r")
			.param("t", UUID.fromString(transactionId))
			.param("r", reviewer)
			.query((rs, row) -> rs.getObject(1, UUID.class))
			.single();
	}

	private static String reviewsOf(String transactionId) {
		return TRADES + "/" + transactionId + "/reviews";
	}

	private static Map<String, Object> review(int stars) {
		return Map.of("stars", stars, "tagCodes", List.of(), "wouldTradeAgain", true, "comment", "Ổn");
	}

	private ResultActions send(UUID user, MockHttpServletRequestBuilder request, Object body, String key)
			throws Exception {
		return mvc.perform(
				as(user, request).header(HeaderNames.IDEMPOTENCY_KEY, key == null ? UUID.randomUUID().toString() : key)
					.contentType(MediaType.APPLICATION_JSON)
					.content(json.writeValueAsString(body)));
	}

	private MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
		return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issueAccessToken(user, Roles.USER).value());
	}

	private JsonNode read(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

}
