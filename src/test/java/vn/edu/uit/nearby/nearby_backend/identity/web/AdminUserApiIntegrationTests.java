package vn.edu.uit.nearby.nearby_backend.identity.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.AdminTokens;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

@IntegrationTest
class AdminUserApiIntegrationTests {

	private static final String ADMIN_USERS = "/api/v1/admin/users";

	@Autowired
	MockMvc mvc;

	@Autowired
	UserRepository users;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	TokenService tokenService;

	private AccountTestClient client;

	private User admin;

	private String adminBearer;

	@BeforeEach
	void createAdmin() {
		client = new AccountTestClient(mvc, users, passwordEncoder, tokenService);
		admin = client.admin();
		adminBearer = AdminTokens.bearer(tokenService, admin.getId(), AdminRole.MODERATOR);
	}

	@Test
	void regularUsersCannotUseAdminEndpoints() throws Exception {
		User user = client.activeUser(AccountTestClient.uniqueEmail());

		mvc.perform(get(ADMIN_USERS).header(HttpHeaders.AUTHORIZATION, client.bearerFor(user)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
	}

	@Test
	void singleUserIsShownToAdmins() throws Exception {
		User user = client.activeUser(AccountTestClient.uniqueEmail());

		mvc.perform(get(ADMIN_USERS + "/" + user.getId()).header(HttpHeaders.AUTHORIZATION, adminBearer))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value(user.emailAddress().orElseThrow().value()))
			.andExpect(jsonPath("$.phone").value(user.phoneNumber().orElseThrow().value()))
			.andExpect(jsonPath("$.emailVerified").value(true));
	}

	@Test
	void searchFindsUsersByEmailAndPagesNewestFirst() throws Exception {
		String marker = UUID.randomUUID().toString().substring(0, 8);
		User oldest = client.activeUser("first-" + marker + "@example.com");
		User middle = client.activeUser("second-" + marker + "@example.com");
		User newest = client.activeUser("third-" + marker + "@example.com");

		MvcResult firstPage = search("?query=" + marker.toUpperCase() + "&limit=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.hasMore").value(true))
			.andReturn();
		List<String> firstIds = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.items[*].id");
		String cursor = AccountTestClient.read(firstPage, "$.nextCursor");

		MvcResult secondPage = search("?query=" + marker + "&limit=2&cursor=" + cursor).andExpect(status().isOk())
			.andExpect(jsonPath("$.hasMore").value(false))
			.andReturn();
		List<String> secondIds = JsonPath.read(secondPage.getResponse().getContentAsString(), "$.items[*].id");

		assertThat(firstIds).containsExactly(newest.getId().toString(), middle.getId().toString());
		assertThat(secondIds).containsExactly(oldest.getId().toString());
	}

	@Test
	void searchFiltersByStatus() throws Exception {
		String marker = UUID.randomUUID().toString().substring(0, 8);
		client.activeUser("active-" + marker + "@example.com");
		User locked = client.activeUser("locked-" + marker + "@example.com");
		jdbc.sql("UPDATE users SET status = 'BANNED' WHERE id = :id").param("id", locked.getId()).update();

		search("?query=" + marker + "&status=BANNED").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").value(locked.getId().toString()));
	}

	@Test
	void searchTreatsLikeWildcardsLiterally() throws Exception {
		search("?query=%25").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void invalidCursorIsRejected() throws Exception {
		search("?cursor=not-a-cursor").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
	}

	private ResultActions search(String query) throws Exception {
		return mvc.perform(get(ADMIN_USERS + query).header(HttpHeaders.AUTHORIZATION, adminBearer));
	}

}
