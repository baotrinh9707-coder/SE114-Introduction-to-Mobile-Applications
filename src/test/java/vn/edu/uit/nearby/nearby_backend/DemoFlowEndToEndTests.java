package vn.edu.uit.nearby.nearby_backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.areaverification.application.AreaTestAccounts;
import vn.edu.uit.nearby.nearby_backend.areaverification.application.AreaVerificationService;
import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.identity.application.consent.LocationConsentService;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.listing.application.ListingTestData;
import vn.edu.uit.nearby.nearby_backend.listing.application.ListingTestData.Seller;
import vn.edu.uit.nearby.nearby_backend.listing.infrastructure.ListingImageRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * W12-C: the core demo with two accounts, through the REST API only and with no module
 * mocked: post a listing → find it nearby → offer → accept → arrange a meeting → both
 * check in → hand over and receive → both review → both reputations are updated. It is
 * the script of the live demo (docs/demo/demo-guide.md), checked on every CI run.
 */
@IntegrationTest
@DisplayName("W12-C two-account demo flow")
class DemoFlowEndToEndTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	TokenService tokens;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	UserRepository users;

	@Autowired
	LocationConsentService consents;

	@Autowired
	AppParameters parameters;

	@Autowired
	AreaVerificationService areaVerification;

	@Autowired
	ListingImageRepository images;

	@Autowired
	TransactionTemplate transaction;

	@Test
	@DisplayName("post → find nearby → offer → meet → check in → complete → review → reputation")
	void sellerAndBuyerCompleteOneTrade() throws Exception {
		ListingTestData data = new ListingTestData(new AreaTestAccounts(users, consents, parameters), areaVerification,
				images, transaction);
		// Two accounts verified about 220 m apart near UIT.
		Seller seller = data.aSeller();
		GeoPoint buyerHome = new GeoPoint(ListingTestData.UIT.latitude() + 0.002, ListingTestData.UIT.longitude());
		Seller buyer = data.aSellerAt(buyerHome);
		GeoPoint pin = seller.areaCenter();

		// 1. The seller posts a listing with one photo.
		String listingId = read(send(seller.id(), post("/api/v1/listings"),
				Map.of("areaId", seller.areaId(), "title", "Xe đạp mini Nhật", "description", "Đi êm, mới thay lốp",
						"condition", "USED", "priceVnd", 900_000, "categoryId", 1, "latitude", pin.latitude(),
						"longitude", pin.longitude(), "imageIds", List.of(data.readyImage(seller.id()))),
				null)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("ACTIVE"))).at("/id").asString();

		// 2. The buyer finds it in the nearby feed and opens it.
		mvc.perform(as(buyer.id(), get("/api/v1/feed")).param("lat", String.valueOf(buyerHome.latitude()))
			.param("lon", String.valueOf(buyerHome.longitude())))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", hasItem(listingId)));
		mvc.perform(as(buyer.id(), get("/api/v1/listings/" + listingId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pin").doesNotExist());

		// 3. The buyer offers 850 000 đ; the seller accepts and the listing is reserved.
		String tradeId = read(
				send(buyer.id(), post("/api/v1/transactions"), Map.of("listingId", listingId, "price", 850_000), null)
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.summary.status").value("OFFERED")))
			.at("/summary/id")
			.asString();
		send(seller.id(), post("/api/v1/transactions/{id}/accept", tradeId), Map.of("version", 0), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.status").value("ACCEPTED"));
		assertThat(listingStatus(listingId)).isEqualTo("RESERVED");

		// 4. They agree on a meeting at the pin in ten minutes.
		String appointmentId = read(send(
				buyer.id(), post("/api/v1/transactions/{id}/appointments", tradeId), Map.of("meetAt",
						Instant.now().plusSeconds(600).toString(), "placeName", "Cổng trường", "point", point(pin)),
				null)
			.andExpect(status().isCreated())).at("/id").asString();
		send(seller.id(), post("/api/v1/appointments/{id}/confirm", appointmentId), Map.of(), null)
			.andExpect(status().isOk());
		mvc.perform(as(seller.id(), get("/api/v1/transactions/" + tradeId)))
			.andExpect(jsonPath("$.appointments[0].status").value("CONFIRMED"))
			.andExpect(jsonPath("$.appointments[0].placeName").value("Cổng trường"));

		// 5. Both check in at the meeting point.
		checkIn(buyer.id(), appointmentId, pin);
		checkIn(seller.id(), appointmentId, pin);
		mvc.perform(as(buyer.id(), get("/api/v1/appointments/{id}/check-ins/status", appointmentId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("BOTH_NEAR_MEETING"));

		// 6. The seller hands over, the buyer confirms receipt: COMPLETED and SOLD.
		long version = read(mvc.perform(as(buyer.id(), get("/api/v1/transactions/" + tradeId)))).at("/version")
			.asLong();
		send(seller.id(), post("/api/v1/transactions/{id}/confirm-handover", tradeId), Map.of("version", version), null)
			.andExpect(status().isOk());
		send(buyer.id(), post("/api/v1/transactions/{id}/confirm-receipt", tradeId), Map.of("version", version + 1),
				null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.status").value("COMPLETED"));
		assertThat(listingStatus(listingId)).isEqualTo("SOLD");

		// 7. Both review each other; the second review publishes both.
		review(buyer.id(), tradeId, List.of("FRIENDLY"));
		review(seller.id(), tradeId, List.of());
		assertThat(jdbc.sql("SELECT status FROM reviews WHERE transaction_id = :t")
			.param("t", UUID.fromString(tradeId))
			.query(String.class)
			.list()).containsExactly("PUBLISHED", "PUBLISHED");

		// 8. Both reputations count the trade and the review; the public list shows it.
		for (UUID user : List.of(seller.id(), buyer.id())) {
			await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
				JsonNode panel = read(
						mvc.perform(as(user, get("/api/v1/users/me/reputation"))).andExpect(status().isOk()));
				assertThat(panel.at("/completedCount").asInt()).isEqualTo(1);
				assertThat(panel.at("/reviewCount").asInt()).isEqualTo(1);
			});
		}
		mvc.perform(get("/api/v1/users/" + seller.id() + "/reviews"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].stars").value(5));
	}

	private void checkIn(UUID user, String appointmentId, GeoPoint at) throws Exception {
		String nonce = read(send(user, post("/api/v1/appointments/{id}/check-ins/nonce", appointmentId), Map.of(), null)
			.andExpect(status().isOk())).at("/nonce").asString();
		send(user, post("/api/v1/appointments/{id}/check-ins", appointmentId),
				Map.of("nonce", nonce, "point", point(at), "accuracyMeters", 10.0, "fixTime", Instant.now().toString()),
				null)
			.andExpect(status().isOk());
	}

	private void review(UUID user, String tradeId, List<String> tags) throws Exception {
		send(user, post("/api/v1/transactions/{id}/reviews", tradeId),
				Map.of("stars", 5, "tagCodes", tags, "wouldTradeAgain", true, "comment", "Giao dịch nhanh, đúng hẹn"),
				null)
			.andExpect(status().isCreated());
	}

	private String listingStatus(String listingId) {
		return jdbc.sql("SELECT status FROM listings WHERE id = :id")
			.param("id", UUID.fromString(listingId))
			.query(String.class)
			.single();
	}

	private static Map<String, Object> point(GeoPoint at) {
		return Map.of("latitude", at.latitude(), "longitude", at.longitude());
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
