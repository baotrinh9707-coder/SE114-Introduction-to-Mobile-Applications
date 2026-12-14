package vn.edu.uit.nearby.nearby_backend.reputation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReputationTestSupport;
import vn.edu.uit.nearby.nearby_backend.reputation.application.ReviewPublicationJob;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * The review REST API: status codes, RFC 9457 bodies, Idempotency-Key, 404 for strangers
 * and the A26, A11, A31 flows (FR-RP-02..05, UC-RV-01).
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class ReviewApiIntegrationTests extends ReputationTestSupport {

	private static final String NEGATIVE_CODES = "LATE|NOT_AS_DESCRIBED|RUDE|NO_RESPONSE";

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	TokenService tokens;

	@Autowired
	ReviewPublicationJob publicationJob;

	@Autowired
	UserRepository users;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Test
	@DisplayName("UC-RV-01 step 4: GET /review-tags lists the nine active tags; 401 without a token")
	void tags() throws Exception {
		mvc.perform(as(buyer, get("/api/v1/review-tags")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(9)))
			.andExpect(jsonPath("$[1].code").value("PUNCTUAL"))
			.andExpect(jsonPath("$[1].label").value("Đúng giờ"))
			.andExpect(jsonPath("$[1].polarity").value("POSITIVE"));
		mvc.perform(get("/api/v1/review-tags")).andExpect(status().isUnauthorized());
	}

	@Nested
	@DisplayName("A26 review the partner")
	class Submit {

		@Test
		@DisplayName("201 PENDING; the same Idempotency-Key and body replay the same review; another body is 409")
		void submit() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);
			String key = UUID.randomUUID().toString();
			Map<String, Object> body = review(5, List.of("FRIENDLY"));

			JsonNode first = read(send(buyer, post(reviewsOf(transactionId)), body, key).andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.tags[0].code").value("FRIENDLY"))
				.andExpect(jsonPath("$.version").isNumber()));
			send(buyer, post(reviewsOf(transactionId)), body, key).andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(first.get("id").asString()));
			send(buyer, post(reviewsOf(transactionId)), review(4, List.of()), key).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
		}

		@Test
		@DisplayName("400 IDEMPOTENCY_KEY_REQUIRED; 400 VALIDATION_FAILED for 6 stars or a 501-char comment; 401")
		void formatErrors() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);

			mvc.perform(as(buyer, post(reviewsOf(transactionId))).contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(review(5, List.of()))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
			send(buyer, post(reviewsOf(transactionId)), review(6, List.of()), null).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.errors[0].field").value("stars"));
			Map<String, Object> longComment = new HashMap<>(review(5, List.of()));
			longComment.put("comment", "a".repeat(501));
			send(buyer, post(reviewsOf(transactionId)), longComment, null).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			mvc.perform(post(reviewsOf(transactionId)).contentType(MediaType.APPLICATION_JSON)
				.header(HeaderNames.IDEMPOTENCY_KEY, UUID.randomUUID().toString())
				.content(json.writeValueAsString(review(5, List.of())))).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("UC-RV-01 E1-E5 as RFC 9457 bodies: 422 window, 409 exists, 409 not COMPLETED, 404 stranger, "
				+ "422 tag band")
		void businessErrors() throws Exception {
			UUID late = completedTransaction(buyer, seller);
			moveCompletion(late, Duration.ofDays(15));
			send(buyer, post(reviewsOf(late)), review(5, List.of()), null).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("REVIEW_WINDOW_CLOSED"))
				.andExpect(jsonPath("$.status").value(422))
				.andExpect(jsonPath("$.closesAt").exists());

			UUID done = completedTransaction(buyer, seller);
			send(buyer, post(reviewsOf(done)), review(5, List.of()), null).andExpect(status().isCreated());
			send(buyer, post(reviewsOf(done)), review(5, List.of()), null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("REVIEW_EXISTS"))
				.andExpect(jsonPath("$.reviewId").exists());

			send(buyer, post(reviewsOf(acceptedTransaction(buyer, seller))), review(5, List.of()), null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TX_STATE_CONFLICT"));

			send(UUID.randomUUID(), post(reviewsOf(done)), review(5, List.of()), null).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));

			send(seller, post(reviewsOf(done)), review(5, List.of("RUDE")), null)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.errors[0].field").value("tagCodes"));
		}

		@Test
		@DisplayName("FR-RP-04 (D5): PATCH edits a PENDING review; 409 VERSION_CONFLICT, 404 for another user")
		void edit() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);
			JsonNode created = read(send(buyer, post(reviewsOf(transactionId)), review(5, List.of()), null));
			String path = "/api/v1/reviews/" + created.get("id").asString();
			Map<String, Object> edit = new HashMap<>(review(2, List.of("LATE")));
			edit.put("version", created.get("version").asLong());

			mvc.perform(json(as(buyer, patch(path)), edit))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.stars").value(2))
				.andExpect(jsonPath("$.tags[0].code").value("LATE"));
			mvc.perform(json(as(buyer, patch(path)), edit))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
			mvc.perform(json(as(seller, patch(path)), edit))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("REVIEW_NOT_FOUND"));
		}

	}

	@Nested
	@DisplayName("A26 context, A11 public list, A31 trust panel")
	class Reads {

		@Test
		@DisplayName("FR-RP-04 reading S8: neither side sees the other's review before both are PUBLISHED")
		void contextHidesThePartnerReview() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);
			mvc.perform(as(buyer, get(contextOf(transactionId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.canReview").value(true))
				.andExpect(jsonPath("$.myRole").value("BUYER"))
				.andExpect(jsonPath("$.listingTitle").value("Xe đạp"))
				.andExpect(jsonPath("$.daysLeft").value(14))
				.andExpect(jsonPath("$.myReview").doesNotExist());
			send(seller, post(reviewsOf(transactionId)), review(3, List.of("PUNCTUAL", "LATE")), null);

			mvc.perform(as(buyer, get(contextOf(transactionId)))).andExpect(jsonPath("$.partnerReview").doesNotExist());
			mvc.perform(as(seller, get(contextOf(transactionId))))
				.andExpect(jsonPath("$.canReview").value(false))
				.andExpect(jsonPath("$.myReview.status").value("PENDING"))
				.andExpect(jsonPath("$.partnerReview").doesNotExist());

			send(buyer, post(reviewsOf(transactionId)), review(5, List.of()), null)
				.andExpect(jsonPath("$.status").value("PUBLISHED"));

			mvc.perform(as(buyer, get(contextOf(transactionId))))
				.andExpect(jsonPath("$.partnerReview.stars").value(3))
				.andExpect(jsonPath("$.partnerReview.positiveTags[*].code", hasItem("PUNCTUAL")))
				.andExpect(jsonPath("$.partnerReview.positiveTags[*].code", not(hasItem("LATE"))));
			mvc.perform(as(UUID.randomUUID(), get(contextOf(transactionId))))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
		}

		@Test
		@DisplayName("FR-RP-04: a single review is shown on A11 only after 3 days (+ the 15-minute job)")
		void singleReviewAfterThreeDays() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);
			send(buyer, post(reviewsOf(transactionId)), review(5, List.of()), null);
			mvc.perform(get(reviewsAbout(seller))).andExpect(jsonPath("$.items", hasSize(0)));

			publicationJob.runAt(Instant.now().plus(Duration.ofDays(3)).plus(Duration.ofMinutes(15)));

			mvc.perform(get(reviewsAbout(seller))).andExpect(jsonPath("$.items", hasSize(1)));
		}

		@Test
		@DisplayName("FR-RP-05, UC-AC-11: guests read A11 page by page, newest first, positive tags only")
		void publicListPages() throws Exception {
			for (int i = 0; i < 3; i++) {
				UUID transactionId = completedTransaction(UUID.randomUUID(), seller);
				UUID partner = jdbc.sql("SELECT buyer_id FROM transactions WHERE id = :id")
					.param("id", transactionId)
					.query(UUID.class)
					.single();
				send(partner, post(reviewsOf(transactionId)), review(3, List.of("FRIENDLY", "LATE")), null);
				send(seller, post(reviewsOf(transactionId)), review(5, List.of()), null);
			}

			JsonNode first = read(mvc.perform(get(reviewsAbout(seller) + "?limit=2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(2)))
				.andExpect(jsonPath("$.hasMore").value(true))
				.andExpect(jsonPath("$.items[0].reviewer.displayName").value("Người dùng đã xoá"))
				.andExpect(jsonPath("$.items[0].positiveTags[*].code", not(hasItem("LATE")))));
			mvc.perform(get(reviewsAbout(seller) + "?limit=2&cursor=" + first.get("nextCursor").asString()))
				.andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.hasMore").value(false));
			mvc.perform(get(reviewsAbout(seller) + "?cursor=%%%"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
		}

		@Test
		@DisplayName("FR-ID-12, FR-RP-05 reading S9: A31 shows score, tier, counts and negative tags only aggregated")
		void trustPanel() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);
			send(buyer, post(reviewsOf(transactionId)), review(2, List.of("LATE", "RUDE")), null);
			send(seller, post(reviewsOf(transactionId)), review(5, List.of()), null);

			awaitSnapshots(seller, 2);
			mvc.perform(as(seller, get("/api/v1/users/me/reputation")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tier").value("NEW"))
				.andExpect(jsonPath("$.reviewCount").value(1))
				.andExpect(jsonPath("$.completedCount").value(1))
				.andExpect(jsonPath("$.responseRate").doesNotExist())
				.andExpect(jsonPath("$.negativeFeedback[*].code", hasItem("LATE")))
				.andExpect(jsonPath("$.negativeFeedback[0].count").value(1));
			mvc.perform(get("/api/v1/users/me/reputation")).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("FR-RP-05 acceptance: no public endpoint returns a negative tag code")
		void noPublicEndpointReturnsANegativeTag() throws Exception {
			UUID transactionId = completedTransaction(buyer, seller);
			send(buyer, post(reviewsOf(transactionId)), review(3, List.of("FRIENDLY", "NO_RESPONSE")), null);
			send(seller, post(reviewsOf(transactionId)), review(1, List.of("RUDE", "LATE")), null);
			UUID listing = activeListing(seller);

			for (String path : List.of(reviewsAbout(seller), reviewsAbout(buyer), "/api/v1/users/" + seller,
					"/api/v1/users/" + buyer, "/api/v1/listings/" + listing, "/api/v1/users/" + seller + "/listings")) {
				String body = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
				assertThat(body).as(path).doesNotContainPattern("\"(" + NEGATIVE_CODES + ")\"");
			}
			String panel = mvc.perform(as(seller, get(contextOf(transactionId))))
				.andReturn()
				.getResponse()
				.getContentAsString();
			assertThat(panel).as("the partner's review about the caller").doesNotContain("\"NO_RESPONSE\"");
		}

	}

	@Test
	@DisplayName("ID-W2, LS-W7, LS-W8: the profiles and the A10 seller card carry the real score and tier")
	void profilesAndSellerCardShowTheReputation() throws Exception {
		UUID sellerId = users
			.save(User.register(PhoneNumber.of("+849" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999)),
					"not-a-password", "Người bán", Instant.now()))
			.getId();
		UUID transactionId = completedTransaction(buyer, sellerId);
		UUID listing = activeListing(sellerId);
		send(buyer, post(reviewsOf(transactionId)), review(5, List.of()), null);
		send(sellerId, post(reviewsOf(transactionId)), review(5, List.of()), null);
		awaitScore(sellerId, "62.50");

		mvc.perform(get("/api/v1/users/" + sellerId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reputation.score").value(62.5))
			.andExpect(jsonPath("$.reputation.tier").value("NEW"))
			.andExpect(jsonPath("$.reputation.reviewCount").value(1))
			.andExpect(jsonPath("$.reputation.completedCount").value(1));
		mvc.perform(as(sellerId, get("/api/v1/users/me")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reputation.score").value(62.5))
			.andExpect(jsonPath("$.reputation.responseRate").doesNotExist());
		mvc.perform(get("/api/v1/listings/" + listing))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.seller.score").value(62.5))
			.andExpect(jsonPath("$.seller.tier").value("NEW"));
	}

	private static String reviewsOf(UUID transactionId) {
		return "/api/v1/transactions/" + transactionId + "/reviews";
	}

	private static String contextOf(UUID transactionId) {
		return "/api/v1/transactions/" + transactionId + "/review";
	}

	private static String reviewsAbout(UUID userId) {
		return "/api/v1/users/" + userId + "/reviews";
	}

	private static Map<String, Object> review(int stars, List<String> tags) {
		return Map.of("stars", stars, "tagCodes", tags, "wouldTradeAgain", true, "comment", "Ổn");
	}

	private ResultActions send(UUID user, MockHttpServletRequestBuilder request, Object body, String key)
			throws Exception {
		return mvc.perform(json(
				as(user, request).header(HeaderNames.IDEMPOTENCY_KEY, key == null ? UUID.randomUUID().toString() : key),
				body));
	}

	private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) throws Exception {
		return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
	}

	private MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
		return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issueAccessToken(user, Roles.USER).value());
	}

	private JsonNode read(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

}
