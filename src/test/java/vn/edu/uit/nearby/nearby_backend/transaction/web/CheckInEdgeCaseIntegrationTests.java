package vn.edu.uit.nearby.nearby_backend.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import vn.edu.uit.nearby.nearby_backend.transaction.application.TradeJobs;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TradeTestSupport;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * W10-C: GPS check-in under the conditions a phone meets on the way to a meeting. A
 * check-in is repeated, sent at the wrong time or from the wrong place, or delayed by a
 * lost connection. Missing GPS never counts as a no-show on its own.
 * <p>
 * The meeting pin is (10.77, 106.7). 0.001° of latitude is about 111 m, so a fix at
 * 10.7709 is inside the 100 m radius and one at 10.7712 is outside it.
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
@DisplayName("W10-C GPS check-in edge cases")
class CheckInEdgeCaseIntegrationTests extends TradeTestSupport {

	private static final String BASE = "/api/v1/transactions";

	private static final String APPOINTMENT = "/api/v1/appointments/{id}";

	private static final double PIN_LATITUDE = 10.77;

	private static final double PIN_LONGITUDE = 106.7;

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	TokenService tokens;

	@Autowired
	UserRepository users;

	@Autowired
	LocationConsentService consents;

	@Autowired
	AppParameters parameters;

	@Autowired
	TradeJobs jobs;

	/** The buyer. */
	private UUID attendee;

	/** The seller. */
	private UUID partner;

	private String transactionId;

	private String appointmentId;

	@BeforeEach
	void confirmedMeetingInTenMinutes() throws Exception {
		allowEverything();
		attendee = new AreaTestAccounts(users, consents, parameters).eligibleUser();
		partner = new AreaTestAccounts(users, consents, parameters).eligibleUser();
		JsonNode created = read(
				send(attendee, post(BASE), Map.of("listingId", activeListing(partner), "price", 450_000), null)
					.andExpect(status().isCreated()));
		transactionId = created.at("/summary/id").asString();
		send(partner, post(BASE + "/{id}/accept", transactionId), Map.of("version", 0), null)
			.andExpect(status().isOk());
		appointmentId = read(send(attendee, post(BASE + "/{id}/appointments", transactionId),
				Map.of("meetAt", Instant.now().plusSeconds(600).toString(), "placeName", "Thư viện", "point",
						Map.of("latitude", PIN_LATITUDE, "longitude", PIN_LONGITUDE)),
				null)
			.andExpect(status().isCreated())).at("/id").asString();
		send(partner, post(APPOINTMENT + "/confirm", appointmentId), Map.of(), null).andExpect(status().isOk());
	}

	@Nested
	@DisplayName("Repeated check-ins")
	class Repeated {

		@Test
		@DisplayName("a double tap sends one nonce twice at once: one fix is stored, the other gets 409")
		void doubleTapAtTheSameTime() throws Exception {
			String nonce = issueNonce(attendee);
			Map<String, Object> body = fix(nonce, Instant.now(), PIN_LATITUDE);
			CountDownLatch start = new CountDownLatch(1);
			Callable<Integer> tap = () -> {
				start.await();
				return send(attendee, post(APPOINTMENT + "/check-ins", appointmentId), body, null).andReturn()
					.getResponse()
					.getStatus();
			};
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				List<Future<Integer>> taps = new ArrayList<>();
				taps.add(pool.submit(tap));
				taps.add(pool.submit(tap));
				start.countDown();
				List<Integer> statuses = new ArrayList<>();
				for (Future<Integer> result : taps) {
					statuses.add(result.get(30, TimeUnit.SECONDS));
				}
				assertThat(statuses).containsExactlyInAnyOrder(200, 409);
			}
			finally {
				pool.shutdownNow();
			}
			assertThat(fixCount(attendee)).isOne();
		}

		@Test
		@DisplayName("a delayed older fix arriving after a newer one is refused and does not move the stored fix")
		void olderFixAfterNewerFix() throws Exception {
			Instant newer = Instant.now();
			checkIn(attendee, newer, PIN_LATITUDE).andExpect(status().isOk());

			checkIn(attendee, newer.minusSeconds(20), 10.79).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("CHECK_IN_FIX_STALE"));

			assertThat(fixCount(attendee)).isOne();
			assertThat(storedLatitude(attendee)).isEqualTo(PIN_LATITUDE);
		}

		@Test
		@DisplayName("checking in again keeps one row per person and the status follows the newest fix")
		void checkingInAgainReplacesTheFix() throws Exception {
			checkIn(partner, Instant.now(), PIN_LATITUDE).andExpect(status().isOk());
			checkIn(attendee, Instant.now(), 10.7712).andExpect(status().isOk());
			progress(attendee).andExpect(jsonPath("$.status").value("OUTSIDE_RANGE"));

			checkIn(attendee, Instant.now(), 10.7703).andExpect(status().isOk());
			progress(partner).andExpect(jsonPath("$.status").value("BOTH_NEAR_MEETING"));
			assertThat(fixCount(attendee)).isOne();
			assertThat(fixCount(partner)).isOne();
		}

	}

	@Nested
	@DisplayName("Wrong time")
	class WrongTime {

		@Test
		@DisplayName("after the 30-minute grace the window is closed for a nonce and for a check-in")
		void tooLate() throws Exception {
			String nonce = issueNonce(attendee);
			moveMeeting("now() - interval '31 minutes'");

			send(attendee, post(APPOINTMENT + "/check-ins/nonce", appointmentId), Map.of(), null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_WINDOW_CLOSED"))
				.andExpect(jsonPath("$.closesAt").exists());
			submit(attendee, fix(nonce, Instant.now(), PIN_LATITUDE)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_WINDOW_CLOSED"));
			assertThat(fixCount(attendee)).isZero();
		}

		@Test
		@DisplayName("a fix captured before the window opened is stale even when it is sent inside the window")
		void fixCapturedBeforeTheWindowOpened() throws Exception {
			// The window opened 10 seconds ago; the fix is 30 seconds old.
			moveMeeting("now() + interval '29 minutes 50 seconds'");
			checkIn(attendee, Instant.now().minusSeconds(30), PIN_LATITUDE).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("CHECK_IN_FIX_STALE"));
			checkIn(attendee, Instant.now(), PIN_LATITUDE).andExpect(status().isOk());
		}

		@Test
		@DisplayName("a phone clock running ahead by more than 5 seconds is refused")
		void phoneClockAhead() throws Exception {
			checkIn(attendee, Instant.now().plusSeconds(60), PIN_LATITUDE).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("CHECK_IN_FIX_STALE"));
			assertThat(fixCount(attendee)).isZero();
		}

		@Test
		@DisplayName("a nonce issued just before the window closes expires with the window")
		void nonceNeverOutlivesTheWindow() throws Exception {
			moveMeeting("now() - interval '29 minutes'");
			Instant expiresAt = Instant
				.parse(read(send(attendee, post(APPOINTMENT + "/check-ins/nonce", appointmentId), Map.of(), null)
					.andExpect(status().isOk())).at("/expiresAt").asString());
			Instant closesAt = meetAt().plus(Duration.ofMinutes(30));
			assertThat(expiresAt).isBeforeOrEqualTo(closesAt);
			assertThat(Duration.between(Instant.now(), expiresAt)).isLessThan(Duration.ofMinutes(2));
		}

	}

	@Nested
	@DisplayName("Wrong place")
	class WrongPlace {

		@Test
		@DisplayName("both near each other but 1 km from the pin: OUTSIDE_RANGE")
		void bothAtTheWrongPlace() throws Exception {
			checkIn(attendee, Instant.now(), 10.78).andExpect(status().isOk());
			checkIn(partner, Instant.now(), 10.7801).andExpect(status().isOk());
			progress(attendee).andExpect(jsonPath("$.status").value("OUTSIDE_RANGE"));
			progress(partner).andExpect(jsonPath("$.status").value("OUTSIDE_RANGE"));
		}

		@Test
		@DisplayName("one person at the pin and one 1 km away: OUTSIDE_RANGE, without either position in the body")
		void onePersonAway() throws Exception {
			checkIn(attendee, Instant.now(), PIN_LATITUDE).andExpect(status().isOk());
			checkIn(partner, Instant.now(), 10.78).andExpect(status().isOk());
			JsonNode body = read(progress(attendee).andExpect(jsonPath("$.status").value("OUTSIDE_RANGE")));
			assertThat(body.has("point")).isFalse();
			assertThat(body.has("distanceMeters")).isFalse();
			assertThat(body.size()).isEqualTo(2);
		}

		@Test
		@DisplayName("an imprecise fix (over 100 m accuracy) or an impossible coordinate is rejected with 400")
		void impreciseOrInvalidFix() throws Exception {
			Map<String, Object> imprecise = Map.of("nonce", issueNonce(attendee), "point",
					Map.of("latitude", PIN_LATITUDE, "longitude", PIN_LONGITUDE), "accuracyMeters", 150.0, "fixTime",
					Instant.now().toString());
			submit(attendee, imprecise).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

			Map<String, Object> impossible = Map.of("nonce", issueNonce(attendee), "point",
					Map.of("latitude", 95.0, "longitude", PIN_LONGITUDE), "accuracyMeters", 10.0, "fixTime",
					Instant.now().toString());
			submit(attendee, impossible).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			assertThat(fixCount(attendee)).isZero();
		}

	}

	@Nested
	@DisplayName("Lost connection")
	class LostConnection {

		@Test
		@DisplayName("the receipt was lost: resending with the same Idempotency-Key returns the same receipt")
		void receiptLost() throws Exception {
			String key = UUID.randomUUID().toString();
			Map<String, Object> body = fix(issueNonce(attendee), Instant.now(), PIN_LATITUDE);
			String recordedAt = read(send(attendee, post(APPOINTMENT + "/check-ins", appointmentId), body, key)
				.andExpect(status().isOk())).at("/recordedAt").asString();

			send(attendee, post(APPOINTMENT + "/check-ins", appointmentId), body, key).andExpect(status().isOk())
				.andExpect(jsonPath("$.recordedAt").value(recordedAt));
			assertThat(fixCount(attendee)).isOne();
		}

		@Test
		@DisplayName("the nonce response was lost: a second nonce replaces the first, which then fails")
		void nonceResponseLost() throws Exception {
			String lost = issueNonce(attendee);
			String fresh = issueNonce(attendee);

			submit(attendee, fix(lost, Instant.now(), PIN_LATITUDE)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_NONCE_INVALID"));
			submit(attendee, fix(fresh, Instant.now(), PIN_LATITUDE)).andExpect(status().isOk());
		}

		@Test
		@DisplayName("a fix kept offline for 90 seconds is stale and spends nothing; a new fix with the same nonce "
				+ "succeeds once")
		void fixHeldOffline() throws Exception {
			String nonce = issueNonce(attendee);
			submit(attendee, fix(nonce, Instant.now().minusSeconds(90), PIN_LATITUDE))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("CHECK_IN_FIX_STALE"));
			assertThat(fixCount(attendee)).isZero();

			// The refused attempt is rolled back, so the nonce is still valid.
			submit(attendee, fix(nonce, Instant.now(), PIN_LATITUDE)).andExpect(status().isOk());
			submit(attendee, fix(nonce, Instant.now(), PIN_LATITUDE)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_IN_NONCE_INVALID"));
			assertThat(fixCount(attendee)).isOne();
		}

	}

	@Nested
	@DisplayName("No penalty for missing GPS")
	class NoPenaltyForMissingGps {

		@Test
		@DisplayName("nobody checks in: after the window and the jobs, the meeting stays CONFIRMED with no penalty")
		void noCheckInIsNotANoShow() throws Exception {
			moveMeeting("now() - interval '2 hours'");
			Instant later = Instant.now().plus(Duration.ofDays(3));
			jobs.remindAt(later);
			jobs.confirmNoShowsAt(later);

			assertThat(appointmentStatus()).isEqualTo("CONFIRMED");
			assertThat(transactionStatus(UUID.fromString(transactionId))).isEqualTo("ACCEPTED");
			assertThat(penalties()).isZero();
			progress(attendee).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING"));
		}

		@Test
		@DisplayName("only one person has GPS: the trade can still be completed by both confirmations")
		void completesWithoutBothCheckIns() throws Exception {
			checkIn(attendee, Instant.now(), PIN_LATITUDE).andExpect(status().isOk());
			progress(partner).andExpect(jsonPath("$.status").value("WAITING"));

			long version = read(
					mvc.perform(as(attendee, get(BASE + "/{id}", transactionId))).andExpect(status().isOk()))
				.at("/version")
				.asLong();
			send(partner, post(BASE + "/{id}/confirm-handover", transactionId), Map.of("version", version), null)
				.andExpect(status().isOk());
			send(attendee, post(BASE + "/{id}/confirm-receipt", transactionId), Map.of("version", version + 1), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("COMPLETED"));
			assertThat(penalties()).isZero();
		}

		@Test
		@DisplayName("a no-show report is a person's claim: it is pending, not a penalty, until the contest window ends")
		void reportIsNotAPenaltyByItself() throws Exception {
			moveMeeting("now() - interval '31 minutes'");
			send(attendee, post(APPOINTMENT + "/report-no-show", appointmentId), Map.of(), null)
				.andExpect(status().isOk());

			jobs.confirmNoShowsAt(Instant.now().plus(Duration.ofHours(1)));
			assertThat(appointmentStatus()).isEqualTo("NO_SHOW_REPORTED");
			assertThat(penalties()).isZero();
		}

	}

	private ResultActions checkIn(UUID user, Instant fixTime, double latitude) throws Exception {
		return submit(user, fix(issueNonce(user), fixTime, latitude));
	}

	private ResultActions submit(UUID user, Map<String, Object> body) throws Exception {
		return send(user, post(APPOINTMENT + "/check-ins", appointmentId), body, null);
	}

	private ResultActions progress(UUID user) throws Exception {
		return mvc.perform(as(user, get(APPOINTMENT + "/check-ins/status", appointmentId)));
	}

	private String issueNonce(UUID user) throws Exception {
		return read(send(user, post(APPOINTMENT + "/check-ins/nonce", appointmentId), Map.of(), null)
			.andExpect(status().isOk())).at("/nonce").asString();
	}

	private static Map<String, Object> fix(String nonce, Instant fixTime, double latitude) {
		return Map.of("nonce", nonce, "point", Map.of("latitude", latitude, "longitude", PIN_LONGITUDE),
				"accuracyMeters", 12.0, "fixTime", fixTime.toString());
	}

	private void moveMeeting(String meetAt) {
		jdbc.sql("UPDATE appointments SET meet_at = " + meetAt + " WHERE id = :id")
			.param("id", UUID.fromString(appointmentId))
			.update();
	}

	private Instant meetAt() {
		return jdbc.sql("SELECT meet_at FROM appointments WHERE id = :id")
			.param("id", UUID.fromString(appointmentId))
			.query(java.time.OffsetDateTime.class)
			.single()
			.toInstant();
	}

	private String appointmentStatus() {
		return jdbc.sql("SELECT status FROM appointments WHERE id = :id")
			.param("id", UUID.fromString(appointmentId))
			.query(String.class)
			.single();
	}

	private long fixCount(UUID user) {
		return jdbc.sql("SELECT count(*) FROM appointment_check_ins WHERE appointment_id = :id AND user_id = :user")
			.param("id", UUID.fromString(appointmentId))
			.param("user", user)
			.query(Long.class)
			.single();
	}

	private double storedLatitude(UUID user) {
		return jdbc.sql("""
				SELECT ST_Y(location::geometry) FROM appointment_check_ins
				WHERE appointment_id = :id AND user_id = :user
				""").param("id", UUID.fromString(appointmentId)).param("user", user).query(Double.class).single();
	}

	private long penalties() {
		return jdbc.sql("SELECT count(*) FROM reputation_penalties WHERE user_id IN (:a, :b)")
			.param("a", attendee)
			.param("b", partner)
			.query(Long.class)
			.single();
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
