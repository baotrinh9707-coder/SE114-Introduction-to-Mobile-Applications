package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpGenerator;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpSecret;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.constant.RedisKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.AdminTokens;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * Admin Console API: W01 sign-in (UC-AD-01, FR-AD-01), W16 staff (UC-AD-17, FR-AD-02),
 * W15 audit log (UC-AD-16, FR-AD-03) and W02 statistics (UC-AD-15, FR-AD-04), with RFC
 * 9457 bodies.
 */
@IntegrationTest
class AdminConsoleApiIntegrationTests {

	private static final String TEMPORARY = "TempPass123";

	private static final String CHOSEN = "NewSecret456";

	private static final AtomicInteger IP = new AtomicInteger();

	@Autowired
	MockMvc mvc;

	@Autowired
	UserRepository users;

	@Autowired
	UserRoleStore userRoles;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Autowired
	TokenService tokens;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	StringRedisTemplate redis;

	private final Map<UUID, String> secrets = new HashMap<>();

	@Nested
	@DisplayName("W01 sign-in (UC-AD-01, FR-AD-01)")
	class SignIn {

		@Test
		@DisplayName("FR-AD-01 acceptance: first sign-in enrols TOTP, changes the password, then gets an ADMIN_WEB + mfa session")
		void firstSignIn() throws Exception {
			User admin = admin(AdminRole.SUPER_ADMIN);

			MvcResult enrol = login(email(admin), TEMPORARY, null).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("TOTP_ENROLLMENT_REQUIRED"))
				.andExpect(jsonPath("$.expiresAt").isNotEmpty())
				.andReturn();
			String enrollmentToken = read(enrol, "$.enrollmentToken");
			MvcResult secretResult = postJson("/api/v1/admin/auth/totp/enrollment",
					"{\"enrollmentToken\":\"%s\"}".formatted(enrollmentToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.otpauthUri").value(startsWith("otpauth://totp/")))
				.andReturn();
			String secret = read(secretResult, "$.secret");
			MvcResult change = postJson("/api/v1/admin/auth/totp/enrollment/confirm",
					"{\"enrollmentToken\":\"%s\",\"code\":\"%s\"}".formatted(enrollmentToken, code(secret)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"))
				.andReturn();
			MvcResult session = postJson("/api/v1/admin/auth/password",
					"{\"passwordChangeToken\":\"%s\",\"newPassword\":\"%s\"}"
						.formatted(read(change, "$.passwordChangeToken"), CHOSEN))
				.andExpect(status().isOk())
				.andReturn();

			String accessToken = read(session, "$.accessToken");
			String claims = new String(Base64.getUrlDecoder().decode(accessToken.split("\\.")[1]));
			assertThat(claims).contains("\"client\":\"ADMIN_WEB\"").contains("\"mfa\":true").contains("SUPER_ADMIN");
			mvc.perform(get("/api/v1/admin/staff").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk());
		}

		@Test
		@DisplayName("plan R16: wrong TOTP is the same 401 as a wrong password; 5 failures lock the account (429)")
		void wrongCodeAndLockout() throws Exception {
			User admin = enrolledAdmin(AdminRole.MODERATOR);
			String email = email(admin);

			login(email, CHOSEN, "000000").andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
			login(email, "WrongPass9", null).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
			for (int i = 0; i < 3; i++) {
				login(email, CHOSEN, "000000");
			}
			login(email, CHOSEN, "123456").andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("LOGIN_LOCKED"))
				.andExpect(header().exists(HttpHeaders.RETRY_AFTER));
		}

		@Test
		@DisplayName("FR-AD-01: refresh rotates; logout ends the session and its access token at once")
		void refreshAndLogout() throws Exception {
			User admin = enrolledAdmin(AdminRole.FINANCE);
			MvcResult session = login(email(admin), CHOSEN, code(secretOf(admin))).andExpect(status().isOk())
				.andReturn();
			String refreshToken = read(session, "$.refreshToken");

			MvcResult refreshed = postJson("/api/v1/admin/auth/refresh",
					"{\"refreshToken\":\"%s\"}".formatted(refreshToken))
				.andExpect(status().isOk())
				.andReturn();
			String accessToken = read(refreshed, "$.accessToken");
			mvc.perform(get("/api/v1/admin/payments").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk());
			postJson("/api/v1/admin/auth/logout",
					"{\"refreshToken\":\"%s\"}".formatted(read(refreshed, "$.refreshToken")))
				.andExpect(status().isNoContent());

			mvc.perform(get("/api/v1/admin/payments").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isUnauthorized());
			postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(refreshToken))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
		}

		@Test
		@DisplayName("FR-AD-01 acceptance: a session idle for 31 minutes is refused with 401 ADMIN_SESSION_EXPIRED")
		void idleSessionIsRefused() throws Exception {
			User admin = enrolledAdmin(AdminRole.SUPPORT);
			MvcResult session = login(email(admin), CHOSEN, code(secretOf(admin))).andExpect(status().isOk())
				.andReturn();
			jdbc.sql("UPDATE refresh_tokens SET created_at = now() - interval '31 minutes' WHERE user_id = :id")
				.param("id", admin.getId())
				.update();

			postJson("/api/v1/admin/auth/refresh",
					"{\"refreshToken\":\"%s\"}".formatted(read(session, "$.refreshToken")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ADMIN_SESSION_EXPIRED"));
		}

		@Test
		@DisplayName("D16: /auth/login gives an admin account no admin rights: 403 ACCESS_DENIED on /admin/**")
		void androidLoginHasNoAdminRights() throws Exception {
			User admin = enrolledAdmin(AdminRole.SUPER_ADMIN);
			MvcResult android = postJson("/api/v1/auth/login",
					"{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email(admin), CHOSEN))
				.andExpect(status().isOk())
				.andReturn();

			mvc.perform(get("/api/v1/admin/staff").header(HttpHeaders.AUTHORIZATION,
					"Bearer " + read(android, "$.accessToken")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
		}

		@Test
		@DisplayName("ADM field rule: a TOTP code that is not 6 digits is 400 VALIDATION_FAILED")
		void malformedCode() throws Exception {
			login("someone@example.com", "Secret123", "12ab").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}

	}

	@Nested
	@DisplayName("W16 staff (UC-AD-17), W15 audit log (UC-AD-16), W02 statistics (UC-AD-15)")
	class Console {

		@Test
		@DisplayName("FR-AD-03: each W16 command leaves exactly one audit row with IP and request id; W15 finds it, "
				+ "naming the actor (BG-1)")
		void staffCommandsAreAuditedOnce() throws Exception {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			String bearer = AdminTokens.bearer(tokens, superAdmin.getId(), AdminRole.SUPER_ADMIN);
			String email = "new-staff-" + UUID.randomUUID() + "@example.com";

			MvcResult created = mvc
				.perform(json(post("/api/v1/admin/staff"), bearer,
						"""
								{"email":"%s","displayName":"New Staff","temporaryPassword":"TempPass123","roles":["MODERATOR"]}"""
							.formatted(email))
					.header("X-Request-Id", "req-staff-1"))
				.andExpect(status().isCreated())
				.andExpect(header().string("X-Request-Id", "req-staff-1"))
				.andExpect(jsonPath("$.roles[0]").value("MODERATOR"))
				.andExpect(jsonPath("$.totpEnrolled").value(false))
				.andReturn();
			String staffId = read(created, "$.id");
			mvc.perform(json(put("/api/v1/admin/staff/{id}/roles", staffId), bearer, "{\"roles\":[\"FINANCE\"]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.roles[0]").value("FINANCE"));

			assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE target_id = :id")
				.param("id", staffId)
				.query(Integer.class)
				.single()).isEqualTo(2);
			mvc.perform(get("/api/v1/admin/audit-log").param("targetType", "STAFF")
				.param("targetId", staffId)
				.header(HttpHeaders.AUTHORIZATION, bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(2))
				.andExpect(jsonPath("$.items[0].action").value("STAFF_ROLES_CHANGED"))
				.andExpect(jsonPath("$.items[0].before.roles[0]").value("MODERATOR"))
				.andExpect(jsonPath("$.items[1].action").value("STAFF_CREATED"))
				.andExpect(jsonPath("$.items[1].requestId").value("req-staff-1"))
				.andExpect(jsonPath("$.items[1].ip").value("127.0.0.1"))
				.andExpect(jsonPath("$.items[1].actorRoles").value("SUPER_ADMIN"))
				.andExpect(jsonPath("$.items[1].actorId").value(superAdmin.getId().toString()))
				.andExpect(jsonPath("$.items[1].actorName").value("Api Admin"));
		}

		@Test
		@DisplayName("W16 errors: 409 EMAIL_UNAVAILABLE, 404 STAFF_NOT_FOUND, 400 empty roles, 400 INVALID_CURSOR on W15")
		void staffErrors() throws Exception {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			String bearer = AdminTokens.bearer(tokens, superAdmin.getId(), AdminRole.SUPER_ADMIN);

			mvc.perform(json(post("/api/v1/admin/staff"), bearer,
					"""
							{"email":"%s","displayName":"Twin","temporaryPassword":"TempPass123","roles":["SUPPORT"]}"""
						.formatted(email(superAdmin))))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EMAIL_UNAVAILABLE"));
			mvc.perform(json(post("/api/v1/admin/staff/{id}/disable", UUID.randomUUID()), bearer, "{\"reason\":\"x\"}"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("STAFF_NOT_FOUND"));
			mvc.perform(json(put("/api/v1/admin/staff/{id}/roles", superAdmin.getId()), bearer, "{\"roles\":[]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			mvc.perform(get("/api/v1/admin/audit-log").param("cursor", "bad").header(HttpHeaders.AUTHORIZATION, bearer))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
		}

		@Test
		@DisplayName("R17: a role change ends the account's admin-web session; its refresh is refused")
		void roleChangeEndsSessions() throws Exception {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			User moderator = enrolledAdmin(AdminRole.MODERATOR);
			MvcResult session = login(email(moderator), CHOSEN, code(secretOf(moderator))).andExpect(status().isOk())
				.andReturn();

			mvc.perform(json(put("/api/v1/admin/staff/{id}/roles", moderator.getId()),
					AdminTokens.bearer(tokens, superAdmin.getId(), AdminRole.SUPER_ADMIN), "{\"roles\":[\"SUPPORT\"]}"))
				.andExpect(status().isOk());

			mvc.perform(get("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION,
					"Bearer " + read(session, "$.accessToken")))
				.andExpect(status().isUnauthorized());
			postJson("/api/v1/admin/auth/refresh",
					"{\"refreshToken\":\"%s\"}".formatted(read(session, "$.refreshToken")))
				.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("UI-G2 (UC-AD-02 A3): a moderator lists active MODERATOR and SUPER_ADMIN staff by id and name only")
		void assignees() throws Exception {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			User moderator = admin(AdminRole.MODERATOR);
			User finance = admin(AdminRole.FINANCE);
			User support = admin(AdminRole.SUPPORT);
			User disabledModerator = admin(AdminRole.MODERATOR);
			mvc.perform(json(post("/api/v1/admin/staff/{id}/disable", disabledModerator.getId()),
					AdminTokens.bearer(tokens, superAdmin.getId(), AdminRole.SUPER_ADMIN), "{\"reason\":\"left\"}"))
				.andExpect(status().isOk());

			MvcResult listed = mvc
				.perform(get("/api/v1/admin/staff/assignees").header(HttpHeaders.AUTHORIZATION,
						AdminTokens.bearer(tokens, moderator.getId(), AdminRole.MODERATOR)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").isNotEmpty())
				.andExpect(jsonPath("$[0].displayName").isNotEmpty())
				.andExpect(jsonPath("$[0].email").doesNotExist())
				.andExpect(jsonPath("$[0].roles").doesNotExist())
				.andReturn();

			List<String> ids = JsonPath.read(listed.getResponse().getContentAsString(), "$[*].id");
			assertThat(ids).contains(superAdmin.getId().toString(), moderator.getId().toString())
				.doesNotContain(finance.getId().toString(), support.getId().toString(),
						disabledModerator.getId().toString());
		}

		@Test
		@DisplayName("W02: every role reads the statistics; a range of more than 366 days is 400 INVALID_STATISTICS_RANGE")
		void statistics() throws Exception {
			String bearer = AdminTokens.bearer(tokens, UUID.randomUUID(), AdminRole.SUPPORT);
			LocalDate today = LocalDate.now();

			mvc.perform(get("/api/v1/admin/statistics").param("from", today.minusDays(6).toString())
				.param("to", today.toString())
				.param("granularity", "DAY")
				.header(HttpHeaders.AUTHORIZATION, bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.buckets.length()").value(7))
				.andExpect(jsonPath("$.buckets[0].reports").value(0));
			mvc.perform(get("/api/v1/admin/statistics").param("from", "2020-01-01")
				.param("to", "2021-06-01")
				.header(HttpHeaders.AUTHORIZATION, bearer))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_STATISTICS_RANGE"));
		}

	}

	private ResultActions login(String identifier, String password, String code) throws Exception {
		String totp = code == null ? "" : ",\"totpCode\":\"%s\"".formatted(code);
		return postJson("/api/v1/admin/auth/login",
				"{\"identifier\":\"%s\",\"password\":\"%s\"%s}".formatted(identifier, password, totp));
	}

	private ResultActions postJson(String path, String body) throws Exception {
		String ip = "10.77." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
		return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).with(request -> {
			request.setRemoteAddr(ip);
			return request;
		}));
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String bearer,
			String body) {
		return request.header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private User admin(AdminRole... roles) {
		User admin = users.saveAndFlush(User.administrator(EmailAddress.of("api-" + UUID.randomUUID() + "@example.com"),
				passwordEncoder.encode(TEMPORARY), "Api Admin", Instant.now()));
		transactionTemplate.executeWithoutResult(
				status -> userRoles.replace(admin.getId(), Set.of(roles), admin.getId(), Instant.now()));
		return admin;
	}

	/**
	 * An admin who went through the first sign-in: TOTP enrolled, password
	 * {@value #CHOSEN}.
	 */
	private User enrolledAdmin(AdminRole... roles) throws Exception {
		User admin = admin(roles);
		String token = read(login(email(admin), TEMPORARY, null).andReturn(), "$.enrollmentToken");
		String secret = read(
				postJson("/api/v1/admin/auth/totp/enrollment", "{\"enrollmentToken\":\"%s\"}".formatted(token))
					.andReturn(),
				"$.secret");
		String changeToken = read(
				postJson("/api/v1/admin/auth/totp/enrollment/confirm",
						"{\"enrollmentToken\":\"%s\",\"code\":\"%s\"}".formatted(token, code(secret)))
					.andReturn(),
				"$.passwordChangeToken");
		postJson("/api/v1/admin/auth/password",
				"{\"passwordChangeToken\":\"%s\",\"newPassword\":\"%s\"}".formatted(changeToken, CHOSEN))
			.andExpect(status().isOk());
		jdbc.sql("UPDATE refresh_tokens SET revoked_at = now(), revoke_reason = 'LOGOUT' WHERE user_id = :id")
			.param("id", admin.getId())
			.update();
		redis.delete(RedisKeyPrefixes.ADMIN_TOTP_LAST_STEP + admin.getId());
		secrets.put(admin.getId(), secret);
		return admin;
	}

	private String secretOf(User admin) {
		return secrets.get(admin.getId());
	}

	private static String code(String base32Secret) {
		return TotpGenerator.codeAt(TotpSecret.fromBase32(base32Secret).bytes(), TotpGenerator.stepAt(Instant.now()));
	}

	private static String email(User admin) {
		return admin.emailAddress().orElseThrow().value();
	}

	private static String read(MvcResult result, String path) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), path);
	}

}
