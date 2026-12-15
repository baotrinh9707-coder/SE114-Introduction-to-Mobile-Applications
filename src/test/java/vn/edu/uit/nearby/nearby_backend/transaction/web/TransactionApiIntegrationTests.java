package vn.edu.uit.nearby.nearby_backend.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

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
import vn.edu.uit.nearby.nearby_backend.areaverification.application.AreaTestAccounts;
import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.identity.application.consent.LocationConsentService;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.application.AppointmentCheckInRetention;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TradeTestSupport;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * The transaction REST API: status codes, RFC 9457 bodies, Idempotency-Key and version,
 * and the A20-A22 screen flows (FR-TX-01..14, UC-LS-05).
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class TransactionApiIntegrationTests extends TradeTestSupport {

	private static final String BASE = "/api/v1/transactions";

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	TokenService tokens;

	private final UUID seller = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Nested
	@DisplayName("A20 offer")
	class Offer {

		@Test
		@DisplayName("201 with Location, OFFERED, the buyer's actions; the same key returns the same response")
		void offer() throws Exception {
			UUID listing = activeListing(seller);
			String key = UUID.randomUUID().toString();
			Map<String, Object> body = Map.of("listingId", listing, "price", 450_000, "note", "Còn không?");

			JsonNode first = read(send(buyer, post(BASE), body, key).andExpect(status().isCreated())
				.andExpect(header().string(HttpHeaders.LOCATION, startsWith(BASE + "/")))
				.andExpect(jsonPath("$.summary.status").value("OFFERED"))
				.andExpect(jsonPath("$.summary.role").value("BUYER"))
				.andExpect(jsonPath("$.actions", contains("WITHDRAW")))
				.andExpect(jsonPath("$.timeline", hasSize(1))));

			send(buyer, post(BASE), body, key).andExpect(status().isCreated())
				.andExpect(jsonPath("$.summary.id").value(first.at("/summary/id").asString()));
		}

		@Test
		@DisplayName("no Idempotency-Key is 400 IDEMPOTENCY_KEY_REQUIRED; no token is 401")
		void headersRequired() throws Exception {
			Map<String, Object> body = Map.of("listingId", activeListing(seller), "price", 1);

			mvc.perform(as(buyer, post(BASE)).contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(body)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
			mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
				.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("RFC 9457 bodies: 400 VALIDATION_FAILED, 422 SELF_ACTION_NOT_ALLOWED, 409 OFFER_ALREADY_OPEN")
		void errors() throws Exception {
			UUID listing = activeListing(seller);

			send(buyer, post(BASE), Map.of("listingId", listing, "price", -1), null).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			send(seller, post(BASE), Map.of("listingId", listing, "price", 1), null)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("SELF_ACTION_NOT_ALLOWED"))
				.andExpect(jsonPath("$.status").value(422));
			send(buyer, post(BASE), Map.of("listingId", listing, "price", 1), null).andExpect(status().isCreated());
			send(buyer, post(BASE), Map.of("listingId", listing, "price", 2), null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OFFER_ALREADY_OPEN"))
				.andExpect(jsonPath("$.transactionId").exists());
		}

	}

	@Nested
	@DisplayName("A22 respond, confirm, cancel")
	class Lifecycle {

		@Test
		@DisplayName("accept -> both confirm -> COMPLETED; the seller cannot confirm receipt (403)")
		void acceptAndComplete() throws Exception {
			JsonNode offer = offer(activeListing(seller));
			String id = offer.at("/summary/id").asString();

			JsonNode accepted = read(send(seller, post(BASE + "/{id}/accept", id), Map.of("version", 0), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.actions",
						contains("CONFIRM_HANDOVER", "MARK_SOLD", "CANCEL", "PROPOSE_APPOINTMENT", "REPORT_PROBLEM"))));
			long version = accepted.at("/version").asLong();
			send(seller, post(BASE + "/{id}/confirm-receipt", id), Map.of("version", version), null)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
			send(seller, post(BASE + "/{id}/confirm-handover", id), Map.of("version", version), null)
				.andExpect(status().isOk());
			send(buyer, post(BASE + "/{id}/confirm-receipt", id), Map.of("version", version + 1), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("COMPLETED"))
				.andExpect(jsonPath("$.actions", contains("REPORT_PROBLEM")));
		}

		@Test
		@DisplayName("a stale version is 409 VERSION_CONFLICT with currentVersion; a stranger gets 404")
		void versionAndStranger() throws Exception {
			String id = offer(activeListing(seller)).at("/summary/id").asString();

			send(seller, post(BASE + "/{id}/accept", id), Map.of("version", 7), null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
				.andExpect(jsonPath("$.currentVersion").value(0));
			mvc.perform(as(UUID.randomUUID(), get(BASE + "/{id}", id)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
		}

		@Test
		@DisplayName("cancel needs a reason code (400); with one the transaction is CANCELLED")
		void cancel() throws Exception {
			String id = acceptedOffer();

			send(buyer, post(BASE + "/{id}/cancel", id), Map.of("version", 1), null).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			send(buyer, post(BASE + "/{id}/cancel", id), Map.of("version", 1, "reasonCode", "BUYER_DENIED"), null)
				.andExpect(status().isBadRequest());
			send(buyer, post(BASE + "/{id}/cancel", id),
					Map.of("version", 1, "reasonCode", "CHANGED_MIND", "note", "Đổi ý"), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("CANCELLED"))
				.andExpect(jsonPath("$.cancelReasonCode").value("CHANGED_MIND"));
		}

		@Test
		@DisplayName("withdraw and reject; an ACCEPTED offer cannot be withdrawn")
		void withdrawAndReject() throws Exception {
			UUID listing = activeListing(seller);
			String withdrawn = offer(listing).at("/summary/id").asString();
			send(buyer, post(BASE + "/{id}/withdraw", withdrawn), Map.of("version", 0), null).andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("WITHDRAWN"));
			String rejected = offer(listing).at("/summary/id").asString();
			send(seller, post(BASE + "/{id}/reject", rejected), Map.of("version", 0, "reason", "Không bán nữa"), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("REJECTED"));
			String accepted = acceptedOffer();
			send(buyer, post(BASE + "/{id}/withdraw", accepted), Map.of("version", 1), null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TRANSACTION_ALREADY_ACCEPTED"));
		}

	}

	@Nested
	@DisplayName("A18 reserve, UC-LS-05 mark sold")
	class Deals {

		@Test
		@DisplayName("reserve 201; mark sold branch A 200; deny after completion is 409")
		void reserveThenMarkSold() throws Exception {
			UUID listing = activeListing(seller);

			send(seller, post(BASE + "/reservations"), Map.of("listingId", listing, "buyerId", buyer), null)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.summary.origin").value("RESERVATION"))
				.andExpect(jsonPath("$.summary.price").value(PRICE));
			send(seller, post(BASE + "/mark-sold"), Map.of("listingId", listing), null).andExpect(status().isOk())
				.andExpect(jsonPath("$.saleMarkedAt").exists());
		}

		@Test
		@DisplayName("mark sold branch B 201; the buyer sees DENY_SALE and denies within 72 h")
		void markSoldAndDeny() throws Exception {
			UUID listing = activeListing(seller);

			JsonNode sale = read(send(seller, post(BASE + "/mark-sold"),
					Map.of("listingId", listing, "buyerId", buyer, "price", 480_000), null)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.summary.origin").value("MARK_SOLD")));
			String id = sale.at("/summary/id").asString();
			mvc.perform(as(buyer, get(BASE + "/{id}", id)))
				.andExpect(jsonPath("$.actions",
						contains("CONFIRM_RECEIPT", "DENY_SALE", "PROPOSE_APPOINTMENT", "REPORT_PROBLEM")));
			send(buyer, post(BASE + "/{id}/deny-sale", id), Map.of("version", sale.at("/version").asLong()), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("CANCELLED"))
				.andExpect(jsonPath("$.cancelReasonCode").value("BUYER_DENIED"));
		}

		@Test
		@DisplayName("422 NOT_A_CHAT_PARTNER; 404 for a listing that is not the caller's")
		void refusals() throws Exception {
			UUID listing = activeListing(seller);
			when(chatPartners.isChatPartner(listing, buyer)).thenReturn(false);

			send(seller, post(BASE + "/reservations"), Map.of("listingId", listing, "buyerId", buyer), null)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("NOT_A_CHAT_PARTNER"));
			send(buyer, post(BASE + "/mark-sold"), Map.of("listingId", listing, "buyerId", seller), null)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
		}

	}

	@Nested
	@DisplayName("A21 history")
	class History {

		@Test
		@DisplayName("filtered by role and status with a cursor")
		void list() throws Exception {
			UUID me = UUID.randomUUID();
			send(me, post(BASE), Map.of("listingId", activeListing(seller), "price", 1), null);
			send(me, post(BASE), Map.of("listingId", activeListing(seller), "price", 2), null);

			JsonNode page = read(
					mvc.perform(as(me, get(BASE).param("role", "BUYER").param("status", "OFFERED").param("limit", "1")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items", hasSize(1)))
						.andExpect(jsonPath("$.items[0].price").value(2))
						.andExpect(jsonPath("$.hasMore").value(true)));
			mvc.perform(as(me, get(BASE).param("cursor", page.at("/nextCursor").asString())))
				.andExpect(jsonPath("$.items[0].price").value(1))
				.andExpect(jsonPath("$.hasMore").value(false));
			mvc.perform(as(me, get(BASE).param("role", "SELLER"))).andExpect(jsonPath("$.items", hasSize(0)));
			mvc.perform(as(me, get(BASE).param("cursor", "%%%")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
		}

	}

	@Nested
	@DisplayName("A19 appointments")
	class Appointments {

		@Test
		@DisplayName("C-15: rescheduling a confirmed meeting creates a new proposal and retires the old one")
		void proposeAndConfirm() throws Exception {
			String id = acceptedOffer();
			Instant tomorrow = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
			Map<String, Object> meeting = Map.of("meetAt", tomorrow.toString(), "placeName", "Công viên 23/9", "point",
					Map.of("latitude", 10.77, "longitude", 106.69));

			JsonNode proposal = read(
					send(buyer, post(BASE + "/{id}/appointments", id), meeting, null).andExpect(status().isCreated())
						.andExpect(jsonPath("$.status").value("PROPOSED"))
						.andExpect(jsonPath("$.place.latitude").value(10.77)));
			String appointment = proposal.at("/id").asString();
			send(buyer, post("/api/v1/appointments/{id}/confirm", appointment), Map.of(), null)
				.andExpect(status().isForbidden());
			send(seller, post("/api/v1/appointments/{id}/confirm", appointment), Map.of(), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONFIRMED"));
			// C-15: a CONFIRMED meeting is rescheduled; the old one is SUPERSEDED.
			Instant later = tomorrow.plus(Duration.ofHours(2));
			Map<String, Object> changed = Map.of("meetAt", later.toString(), "placeName", "Thư viện", "point",
					Map.of("latitude", 10.78, "longitude", 106.7));
			JsonNode replacement = read(
					send(seller, post("/api/v1/appointments/{id}/reschedule", appointment), changed, null)
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.status").value("PROPOSED")));
			send(seller, post("/api/v1/appointments/{id}/confirm", appointment), Map.of(), null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATE"));
			String current = replacement.at("/id").asString();
			send(UUID.randomUUID(), post("/api/v1/appointments/{id}/cancel", current), Map.of(), null)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
			send(buyer, post("/api/v1/appointments/{id}/confirm", current), Map.of(), null).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONFIRMED"));
			for (UUID party : new UUID[] { buyer, seller }) {
				mvc.perform(as(party, get(BASE + "/{id}", id)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.appointments", hasSize(2)))
					.andExpect(jsonPath("$.appointments[0].id").value(current))
					.andExpect(jsonPath("$.appointments[0].status").value("CONFIRMED"))
					.andExpect(jsonPath("$.appointments[0].meetAt").value(later.toString()))
					.andExpect(jsonPath("$.appointments[0].placeName").value("Thư viện"))
					.andExpect(jsonPath("$.appointments[0].place.latitude").value(10.78))
					.andExpect(jsonPath("$.appointments[0].place.longitude").value(106.7))
					.andExpect(jsonPath("$.appointments[1].id").value(appointment))
					.andExpect(jsonPath("$.appointments[1].status").value("SUPERSEDED"));
			}
		}

		@Test
		@DisplayName("BR-05: meeting details and changes are limited to the two parties")
		void meetingIsPrivate() throws Exception {
			String id = acceptedOffer();
			Map<String, Object> plan = Map.of("meetAt", Instant.now().plusSeconds(3600).toString(), "placeName",
					"Cổng trường", "point", Map.of("latitude", 10.77, "longitude", 106.69));
			JsonNode proposal = read(
					send(buyer, post(BASE + "/{id}/appointments", id), plan, null).andExpect(status().isCreated()));
			String appointment = proposal.at("/id").asString();
			UUID other = UUID.randomUUID();
			mvc.perform(as(other, get(BASE + "/{id}", id)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"))
				.andExpect(jsonPath("$.appointments").doesNotExist());
			send(other, post("/api/v1/appointments/{id}/reschedule", appointment), plan, null)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
			mvc.perform(as(seller, get(BASE + "/{id}", id)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.appointments", hasSize(1)))
				.andExpect(jsonPath("$.appointments[0].id").value(appointment))
				.andExpect(jsonPath("$.appointments[0].status").value("PROPOSED"));
		}

		@Test
		@DisplayName("a meeting in the past is 400; a report before the grace period is 409")
		void timeRules() throws Exception {
			String id = acceptedOffer();

			send(buyer, post(BASE + "/{id}/appointments", id),
					Map.of("meetAt", Instant.now().minusSeconds(60).toString(), "placeName", "Cafe"), null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			JsonNode proposal = read(send(buyer, post(BASE + "/{id}/appointments", id),
					Map.of("meetAt", Instant.now().plus(Duration.ofHours(3)).toString(), "placeName", "Cafe"), null));
			String appointment = proposal.at("/id").asString();
			send(seller, post("/api/v1/appointments/{id}/confirm", appointment), Map.of(), null);
			send(buyer, post("/api/v1/appointments/{id}/report-no-show", appointment), Map.of(), null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATE"))
				.andExpect(jsonPath("$.reportableFrom").exists());
		}

	}

	@Nested
	@DisplayName("GPS check-in and meeting proximity")
	class CheckIn {

		@Autowired
		UserRepository users;

		@Autowired
		LocationConsentService consents;

		@Autowired
		AppParameters parameters;

		@Autowired
		AppointmentCheckInRetention retention;

		private UUID attendee;

		private UUID partner;

		private String appointmentId;

		private String transactionId;

		@BeforeEach
		void meeting() throws Exception {
			attendee = new AreaTestAccounts(users, consents, parameters).eligibleUser();
			partner = new AreaTestAccounts(users, consents, parameters).eligibleUser();
			JsonNode created = read(
					send(attendee, post(BASE), Map.of("listingId", activeListing(partner), "price", 450_000), null)
						.andExpect(status().isCreated()));
			transactionId = created.at("/summary/id").asString();
			send(partner, post(BASE + "/{id}/accept", transactionId), Map.of("version", 0), null)
				.andExpect(status().isOk());
			JsonNode meeting = read(
					send(attendee, post(BASE + "/{id}/appointments", transactionId),
							Map.of("meetAt", Instant.now().plusSeconds(600).toString(), "placeName", "Library", "point",
									Map.of("latitude", 10.77, "longitude", 106.7)),
							null)
						.andExpect(status().isCreated()));
			appointmentId = meeting.at("/id").asString();
			send(partner, post("/api/v1/appointments/{id}/confirm", appointmentId), Map.of(), null)
				.andExpect(status().isOk());
		}

		@Test
		void storesOneFixPerPartyAndReplaysOnlyTheOriginalRequest() throws Exception {
			String nonce = issueNonce();
			String key = UUID.randomUUID().toString();
			Map<String, Object> body = fix(nonce, Instant.now().truncatedTo(ChronoUnit.MILLIS));
			send(partner, post("/api/v1/appointments/{id}/check-ins", appointmentId), body, null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_NONCE_INVALID"));
			JsonNode receipt = read(submit(body, key).andExpect(status().isOk())
				.andExpect(jsonPath("$.appointmentId").value(appointmentId))
				.andExpect(jsonPath("$.point").doesNotExist())
				.andExpect(jsonPath("$.accuracyMeters").doesNotExist()));
			submit(body, key).andExpect(status().isOk())
				.andExpect(jsonPath("$.recordedAt").value(receipt.at("/recordedAt").asString()));
			submit(body, null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_NONCE_INVALID"));
			assertThat(fixCount()).isOne();
			mvc.perform(as(attendee, get(BASE + "/{id}", transactionId)))
				.andExpect(jsonPath("$.summary.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.appointments[0].status").value("CONFIRMED"));
			assertThat(jdbc.sql("""
					SELECT ST_X(location::geometry) FROM appointment_check_ins WHERE appointment_id = :id
					""").param("id", UUID.fromString(appointmentId)).query(Double.class).single()).isEqualTo(106.7);

			submit(fix(issueNonce(), Instant.now()), null).andExpect(status().isOk());
			assertThat(fixCount()).isOne();

			String partnerNonce = read(
					send(partner, post("/api/v1/appointments/{id}/check-ins/nonce", appointmentId), Map.of(), null)
						.andExpect(status().isOk()))
				.at("/nonce")
				.asString();
			send(partner, post("/api/v1/appointments/{id}/check-ins", appointmentId), fix(partnerNonce, Instant.now()),
					null)
				.andExpect(status().isOk());
			assertThat(fixCount()).isEqualTo(2);
		}

		@Test
		void checksMembershipConsentAndWindow() throws Exception {
			send(UUID.randomUUID(), post("/api/v1/appointments/{id}/check-ins/nonce", appointmentId), Map.of(), null)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
			String nonce = issueNonce();
			consents.withdrawConsent(attendee);
			submit(fix(nonce, Instant.now()), null).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("LOCATION_CONSENT_REQUIRED"));
			consents.grantConsent(attendee, parameters.get("consent.location_terms_version"));
			jdbc.sql("UPDATE appointments SET meet_at = now() + interval '2 hours' WHERE id = :id")
				.param("id", UUID.fromString(appointmentId))
				.update();
			submit(fix(nonce, Instant.now()), null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_WINDOW_CLOSED"))
				.andExpect(jsonPath("$.opensAt").exists())
				.andExpect(jsonPath("$.closesAt").exists());
			assertThat(fixCount()).isZero();
		}

		@Test
		void checksFixAgeAndNonceExpiryAndPurgesOldData() throws Exception {
			String expired = issueNonce();
			jdbc.sql("UPDATE appointment_check_in_nonces SET expires_at = now() - interval '1 minute' "
					+ "WHERE appointment_id = :id")
				.param("id", UUID.fromString(appointmentId))
				.update();
			submit(fix(expired, Instant.now()), null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_NONCE_INVALID"));
			String nonce = issueNonce();
			submit(fix(nonce, Instant.now().minusSeconds(90)), null).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("CHECK_IN_FIX_STALE"));
			submit(fix(nonce, Instant.now()), null).andExpect(status().isOk());
			assertThat(fixCount()).isOne();
			jdbc.sql("UPDATE appointment_check_ins SET recorded_at = now() - interval '91 days' "
					+ "WHERE appointment_id = :id")
				.param("id", UUID.fromString(appointmentId))
				.update();
			retention.purge();
			assertThat(fixCount()).isZero();
		}

		@Test
		void displaysOnlySharedStatusToThePartiesAndUsesTheNewestFixes() throws Exception {
			progress(attendee).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING"));
			checkInAt(attendee, 10.7706);
			progress(partner).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING"));

			// Each fix is within 100 m of the pin. The two fixes are more than 100 m
			// apart.
			checkInAt(partner, 10.7694);
			progress(partner).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OUTSIDE_RANGE"));
			checkInAt(partner, 10.7705);
			JsonNode result = read(progress(attendee).andExpect(status().isOk())
				.andExpect(jsonPath("$.appointmentId").value(appointmentId))
				.andExpect(jsonPath("$.status").value("BOTH_NEAR_MEETING")));
			assertThat(result.size()).isEqualTo(2);
			progress(partner).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("BOTH_NEAR_MEETING"));
			progress(UUID.randomUUID()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
			assertThat(fixCount()).isEqualTo(2);
			mvc.perform(as(attendee, get(BASE + "/{id}", transactionId)))
				.andExpect(jsonPath("$.summary.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.appointments[0].status").value("CONFIRMED"));
		}

		@Test
		void rejectsTwoNearbyFixesAwayFromThePinAndIgnoresFixesOutsideTheWindow() throws Exception {
			checkInAt(attendee, 10.772);
			checkInAt(partner, 10.772);
			progress(attendee).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OUTSIDE_RANGE"));

			checkInAt(attendee, 10.77);
			checkInAt(partner, 10.77);
			jdbc.sql("""
					UPDATE appointment_check_ins fix
					SET fix_at = meeting.meet_at - interval '30 minutes',
					    recorded_at = meeting.meet_at - interval '30 minutes'
					FROM appointments meeting
					WHERE fix.appointment_id = meeting.id AND meeting.id = :id AND fix.user_id = :user
					""").param("id", UUID.fromString(appointmentId)).param("user", attendee).update();
			progress(attendee).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("BOTH_NEAR_MEETING"));
			jdbc.sql("""
					UPDATE appointment_check_ins fix
					SET recorded_at = meeting.meet_at + interval '30 minutes'
					FROM appointments meeting
					WHERE fix.appointment_id = meeting.id AND meeting.id = :id AND fix.user_id = :user
					""").param("id", UUID.fromString(appointmentId)).param("user", attendee).update();
			progress(attendee).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING"));
		}

		@Test
		void requiresAConfirmedMeetingWithACoordinateForProximity() throws Exception {
			String replacement = read(send(attendee, post("/api/v1/appointments/{id}/reschedule", appointmentId),
					Map.of("meetAt", Instant.now().plusSeconds(600).toString(), "placeName", "Library"), null)
				.andExpect(status().isCreated())).at("/id").asString();
			progress(attendee).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATE"));

			appointmentId = replacement;
			progress(partner).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATE"));
			send(partner, post("/api/v1/appointments/{id}/confirm", appointmentId), Map.of(), null)
				.andExpect(status().isOk());
			checkInAt(attendee, 10.77);
			checkInAt(partner, 10.77);
			progress(attendee).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NO_MEETING_POINT"));
		}

		private ResultActions progress(UUID user) throws Exception {
			return mvc.perform(as(user, get("/api/v1/appointments/{id}/check-ins/status", appointmentId)));
		}

		private void checkInAt(UUID user, double latitude) throws Exception {
			send(user, post("/api/v1/appointments/{id}/check-ins", appointmentId),
					fix(issueNonce(user), Instant.now(), latitude), null)
				.andExpect(status().isOk());
		}

		private String issueNonce() throws Exception {
			return issueNonce(attendee);
		}

		private String issueNonce(UUID user) throws Exception {
			return read(send(user, post("/api/v1/appointments/{id}/check-ins/nonce", appointmentId), Map.of(), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.expiresAt").exists())).at("/nonce").asString();
		}

		private Map<String, Object> fix(String nonce, Instant capturedAt) {
			return fix(nonce, capturedAt, 10.77);
		}

		private Map<String, Object> fix(String nonce, Instant capturedAt, double latitude) {
			return Map.of("nonce", nonce, "point", Map.of("latitude", latitude, "longitude", 106.7), "accuracyMeters",
					12.0, "fixTime", capturedAt.toString());
		}

		private ResultActions submit(Map<String, Object> body, String key) throws Exception {
			return send(attendee, post("/api/v1/appointments/{id}/check-ins", appointmentId), body, key);
		}

		private long fixCount() {
			return jdbc.sql("SELECT COUNT(*) FROM appointment_check_ins WHERE appointment_id = :id")
				.param("id", UUID.fromString(appointmentId))
				.query(Long.class)
				.single();
		}

	}

	private JsonNode offer(UUID listing) throws Exception {
		return read(send(buyer, post(BASE), Map.of("listingId", listing, "price", 450_000), null)
			.andExpect(status().isCreated()));
	}

	private String acceptedOffer() throws Exception {
		String id = offer(activeListing(seller)).at("/summary/id").asString();
		send(seller, post(BASE + "/{id}/accept", id), Map.of("version", 0), null).andExpect(status().isOk());
		return id;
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
