package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.AdminTokens;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * FR-AD-02 acceptance: "Kiểm thử tự động theo từng vai trò và nhóm endpoint xác nhận ma
 * trận" ({@code tab:perm-admin}); NFR-30: no admin-web session with TOTP → 401/403. One
 * representative endpoint per R1 screen group; W07 is split into the reads (moderator and
 * Finance) and the money approval (Finance, "Hành động tiền").
 */
@IntegrationTest
class AdminPermissionMatrixIntegrationTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	TokenService tokens;

	@ParameterizedTest(name = "{0} {1}: MODERATOR={2} FINANCE={3} SUPPORT={4} SUPER_ADMIN={5}")
	@DisplayName("FR-AD-02: role x endpoint group of tab:perm-admin")
	@CsvSource({ "W02 statistics, STATISTICS, true, true, true, true",
			"W05 user search, USERS, true, false, false, true", "W03 reports, REPORTS, true, false, false, true",
			"W06 sanctions, SANCTIONS, true, false, false, true",
			"W07 disputes (read), DISPUTES, true, true, false, true",
			"W07 money approval, APPROVE, false, true, false, true", "W08 finance, PAYMENTS, false, true, false, true",
			"W15 audit log, AUDIT, false, false, false, true", "W16 staff, STAFF, false, false, false, true",
			"UI-G2 reassign assignees, ASSIGNEES, true, false, false, true" })
	void matrix(String screen, Endpoint endpoint, boolean moderator, boolean finance, boolean support,
			boolean superAdmin) throws Exception {
		assertAllowed(endpoint, AdminRole.MODERATOR, moderator);
		assertAllowed(endpoint, AdminRole.FINANCE, finance);
		assertAllowed(endpoint, AdminRole.SUPPORT, support);
		assertAllowed(endpoint, AdminRole.SUPER_ADMIN, superAdmin);
	}

	@Test
	@DisplayName("NFR-30: no token 401 UNAUTHENTICATED; Android ADMIN token 403 ADMIN_SESSION_REQUIRED; user 403 ACCESS_DENIED")
	void adminSessionIsRequired() throws Exception {
		UUID someone = UUID.randomUUID();

		mvc.perform(get("/api/v1/admin/statistics?from=2026-11-01&to=2026-11-01"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		mvc.perform(get("/api/v1/admin/statistics?from=2026-11-01&to=2026-11-01").header(HttpHeaders.AUTHORIZATION,
				SecurityConstants.BEARER_PREFIX + tokens.issueAccessToken(someone, Roles.ADMIN).value()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ADMIN_SESSION_REQUIRED"));
		mvc.perform(get("/api/v1/admin/statistics?from=2026-11-01&to=2026-11-01").header(HttpHeaders.AUTHORIZATION,
				SecurityConstants.BEARER_PREFIX + tokens.issueAccessToken(someone, Roles.USER).value()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
	}

	private void assertAllowed(Endpoint endpoint, AdminRole role, boolean isAllowed) throws Exception {
		MvcResult result = mvc
			.perform(endpoint.request()
				.header(HttpHeaders.AUTHORIZATION, AdminTokens.bearer(tokens, UUID.randomUUID(), role)))
			.andReturn();
		int status = result.getResponse().getStatus();
		if (isAllowed) {
			assertThat(status).as("%s for %s", endpoint, role).isNotEqualTo(403).isLessThan(500);
		}
		else {
			assertThat(status).as("%s for %s", endpoint, role).isEqualTo(403);
			assertThat(result.getResponse().getContentAsString()).contains("ACCESS_DENIED");
		}
	}

	enum Endpoint {

		STATISTICS, USERS, REPORTS, SANCTIONS, DISPUTES, APPROVE, PAYMENTS, AUDIT, STAFF, ASSIGNEES;

		MockHttpServletRequestBuilder request() {
			return switch (this) {
				case STATISTICS ->
					get("/api/v1/admin/statistics").param("from", "2026-11-01").param("to", "2026-11-02");
				case USERS -> get("/api/v1/admin/users");
				case REPORTS -> get("/api/v1/admin/reports");
				case SANCTIONS -> get("/api/v1/admin/sanctions");
				case DISPUTES -> get("/api/v1/admin/disputes");
				case APPROVE -> post("/api/v1/admin/disputes/{id}/approve", UUID.randomUUID())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"version\":0}");
				case PAYMENTS -> get("/api/v1/admin/payments");
				case AUDIT -> get("/api/v1/admin/audit-log");
				case STAFF -> get("/api/v1/admin/staff");
				case ASSIGNEES -> get("/api/v1/admin/staff/assignees");
			};
		}

	}

}
