package vn.edu.uit.nearby.nearby_backend.moderation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import vn.edu.uit.nearby.nearby_backend.moderation.application.ModerationTestSupport;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;
import vn.edu.uit.nearby.nearby_backend.shared.constant.StorageKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.AdminTokens;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.support.TestImages;

/**
 * The moderation HTTP contract (plan §7, M4): status codes, RFC 9457 bodies with the SRS
 * codes, the admin permissions of {@code tab:perm-admin}, the appeal token (D4) and no
 * reporter leak (plan R3). Business branches are covered by the service tests.
 */
@IntegrationTest
class ModerationApiIntegrationTests extends ModerationTestSupport {

	private static final String PROBLEM_JSON = "application/problem+json";

	@Autowired
	MockMvc mvc;

	@Autowired
	TokenService tokens;

	private String bearer(UUID userId) {
		return SecurityConstants.BEARER_PREFIX + tokens.issueAccessToken(userId, Roles.USER).value();
	}

	private String staff(UUID staffId, AdminRole role) {
		return AdminTokens.bearer(tokens, staffId, role);
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String bearer, String json) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.content(json));
	}

	private ResultActions read(String path, String bearer, Object... variables) throws Exception {
		return mvc.perform(get(path, variables).header(HttpHeaders.AUTHORIZATION, bearer));
	}

	private static String field(MvcResult result, String path) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), path).toString();
	}

	private String phoneOf(UUID userId) {
		return jdbc.sql("SELECT phone_e164 FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	private String reportJson(UUID listingId) {
		return """
				{"targetType":"LISTING","targetId":"%s","reasonId":%d,"description":"Đòi chuyển cọc"}"""
			.formatted(listingId, reasonId("SCAM"));
	}

	private String createReport(UUID reporter, UUID listingId) throws Exception {
		return field(
				send(post("/api/v1/reports"), bearer(reporter), reportJson(listingId)).andExpect(status().isCreated())
					.andReturn(),
				"$.id");
	}

	private MvcResult issueSuspension(UUID userId, UUID moderatorId) throws Exception {
		return send(post("/api/v1/admin/sanctions"), staff(moderatorId, AdminRole.MODERATOR), """
				{"userId":"%s","type":"SUSPENSION","durationDays":7,"reason":"Lừa đảo"}""".formatted(userId))
			.andExpect(status().isCreated())
			.andReturn();
	}

	@Nested
	@DisplayName("A34 reports (FR-MD-01, UC-SP-01)")
	class Reports {

		@Test
		@DisplayName("reasons fit the target type: LISTING has PROHIBITED_ITEM, MESSAGE does not (R20)")
		void reasons() throws Exception {
			UUID userId = user();

			read("/api/v1/report-reasons?targetType=LISTING", bearer(userId)).andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code", hasItem("PROHIBITED_ITEM")));
			read("/api/v1/report-reasons?targetType=MESSAGE", bearer(userId)).andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code", not(hasItem("PROHIBITED_ITEM"))));
		}

		@Test
		@DisplayName("201 OPEN; the reporter sees the status only; a second report in 24 h is 409 REPORT_DUPLICATE")
		void creates() throws Exception {
			UUID reporter = user();
			UUID listingId = listing(user());

			send(post("/api/v1/reports"), bearer(reporter), reportJson(listingId)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("OPEN"))
				.andExpect(jsonPath("$.reasonCode").value("SCAM"));
			send(post("/api/v1/reports"), bearer(reporter), reportJson(listingId)).andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("REPORT_DUPLICATE"));
			read("/api/v1/reports/mine", bearer(reporter)).andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].handledBy").doesNotExist());
		}

		@Test
		@DisplayName("E3: reporting one's own listing is 422 SELF_REPORT_NOT_ALLOWED")
		void refusesSelfReport() throws Exception {
			UUID seller = user();

			send(post("/api/v1/reports"), bearer(seller), reportJson(listing(seller)))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("SELF_REPORT_NOT_ALLOWED"));
		}

		@Test
		@DisplayName("E1: an unknown listing is 404 LISTING_NOT_FOUND; a missing target type is 400 VALIDATION_FAILED")
		void refusesUnknownTarget() throws Exception {
			UUID reporter = user();

			send(post("/api/v1/reports"), bearer(reporter), reportJson(UUID.randomUUID()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
			send(post("/api/v1/reports"), bearer(reporter), """
					{"targetId":"x","reasonId":1}""").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}

		@Test
		@DisplayName("no token is 401 UNAUTHENTICATED")
		void needsSignIn() throws Exception {
			mvc.perform(post("/api/v1/reports").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		}

		@Test
		@DisplayName("D9: an evidence upload URL for a JPEG; a GIF is 400 INVALID_IMAGE")
		void evidenceUpload() throws Exception {
			UUID owner = user();

			send(post("/api/v1/evidence-images/upload-url"), bearer(owner), """
					{"contentType":"image/jpeg","sizeBytes":2000}""").andExpect(status().isOk())
				.andExpect(jsonPath("$.uploadMethod").value("PUT"))
				.andExpect(jsonPath("$.uploadUrl").isNotEmpty());
			send(post("/api/v1/evidence-images/upload-url"), bearer(owner), """
					{"contentType":"image/gif","sizeBytes":2000}""").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
		}

	}

	@Nested
	@DisplayName("W03 report queue (FR-MD-02, UC-AD-02)")
	class Queue {

		@Test
		@DisplayName("claim then UPHELD + REMOVE_LISTING: the listing is REMOVED; the reporter is never shown to "
				+ "the target (R3)")
		void decides() throws Exception {
			UUID reporter = user();
			UUID seller = user();
			UUID listingId = listing(seller);
			String reportId = createReport(reporter, listingId);
			UUID moderatorId = UUID.randomUUID();
			String bearer = staff(moderatorId, AdminRole.MODERATOR);

			MvcResult claimed = send(post("/api/v1/admin/reports/{id}/claim", reportId), bearer, "{\"version\":0}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.report.status").value("IN_REVIEW"))
				.andReturn();
			long version = Long.parseLong(field(claimed, "$.report.version"));
			send(post("/api/v1/admin/reports/{id}/decision", reportId), bearer,
					"""
							{"version":%d,"outcome":"UPHELD","action":"REMOVE_LISTING","reason":"Lừa đảo"}"""
						.formatted(version))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.report.status").value("UPHELD"));

			assertThat(listingStatus(listingId)).isEqualTo("REMOVED");
			assertThat(auditRows("REPORT_UPHELD", reportId)).isOne();
		}

		@Test
		@DisplayName("UI-G3: W03 rows carry the reporter's and the target user's names")
		void rowsCarryNames() throws Exception {
			String reportId = createReport(user(), listing(user()));
			UUID moderatorId = UUID.randomUUID();
			String bearer = staff(moderatorId, AdminRole.MODERATOR);
			send(post("/api/v1/admin/reports/{id}/claim", reportId), bearer, "{\"version\":0}")
				.andExpect(status().isOk());

			read("/api/v1/admin/reports?assignedTo=" + moderatorId, bearer).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].id").value(reportId))
				.andExpect(jsonPath("$.items[0].reporterName").value("Người dùng"))
				.andExpect(jsonPath("$.items[0].targetUserName").value("Người dùng"));
		}

		@Test
		@DisplayName("a stale version is 409 VERSION_CONFLICT (E4)")
		void staleVersion() throws Exception {
			String reportId = createReport(user(), listing(user()));

			send(post("/api/v1/admin/reports/{id}/claim", reportId), staff(UUID.randomUUID(), AdminRole.MODERATOR),
					"{\"version\":7}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
		}

		@Test
		@DisplayName("SUSPEND with 3 days is 400 VALIDATION_FAILED on durationDays (R24)")
		void refusesWrongLength() throws Exception {
			String reportId = createReport(user(), listing(user()));
			String bearer = staff(UUID.randomUUID(), AdminRole.MODERATOR);
			send(post("/api/v1/admin/reports/{id}/claim", reportId), bearer, "{\"version\":0}");

			send(post("/api/v1/admin/reports/{id}/decision", reportId), bearer, """
					{"version":1,"outcome":"UPHELD","action":"SUSPEND","durationDays":3,"reason":"Spam"}""")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}

		@Test
		@DisplayName("tab:perm-admin: FINANCE and SUPPORT get 403 ACCESS_DENIED on W03; a user token on /admin is 403")
		void permissions() throws Exception {
			read("/api/v1/admin/reports", staff(UUID.randomUUID(), AdminRole.FINANCE)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
			read("/api/v1/admin/reports", staff(UUID.randomUUID(), AdminRole.SUPPORT))
				.andExpect(status().isForbidden());
			read("/api/v1/admin/reports", bearer(user())).andExpect(status().isForbidden());
		}

	}

	@Nested
	@DisplayName("W06 sanctions and A36 appeal (FR-MD-05, FR-MD-06, plan D4)")
	class Sanctions {

		@Test
		@DisplayName("a suspension blocks sign-in with 403 ACCOUNT_SUSPENDED carrying sanctionId, appealDeadline and "
				+ "an appeal token")
		void refusesSignInWithAppealToken() throws Exception {
			UUID userId = user();
			String sanctionId = field(issueSuspension(userId, UUID.randomUUID()), "$.id");

			mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(phoneOf(userId), PASSWORD)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"))
				.andExpect(jsonPath("$.sanctionId").value(sanctionId))
				.andExpect(jsonPath("$.appealDeadline").isNotEmpty())
				.andExpect(jsonPath("$.appealToken").isNotEmpty());
			assertThat(accountStatus(userId)).isEqualTo("SUSPENDED");
		}

		@Test
		@DisplayName("D4: the appeal token reads and appeals its sanction, nothing else")
		void appealTokenScope() throws Exception {
			UUID userId = user();
			UUID sanctionId = UUID.fromString(field(issueSuspension(userId, UUID.randomUUID()), "$.id"));
			String appealBearer = SecurityConstants.BEARER_PREFIX + tokens.issueAppealToken(userId, sanctionId).value();

			read("/api/v1/sanctions/{id}", appealBearer, sanctionId).andExpect(status().isOk())
				.andExpect(jsonPath("$.type").value("SUSPENSION"));
			read("/api/v1/sanctions/{id}", appealBearer, UUID.randomUUID()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("SANCTION_NOT_FOUND"));
			read("/api/v1/sanctions/mine", appealBearer).andExpect(status().isForbidden());
			read("/api/v1/reports/mine", appealBearer).andExpect(status().isForbidden());
			send(post("/api/v1/sanctions/{id}/appeal", sanctionId), appealBearer, """
					{"statement":"Tôi không lừa đảo"}""").andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("SUBMITTED"));
			send(post("/api/v1/sanctions/{id}/appeal", sanctionId), appealBearer, """
					{"statement":"Lần hai"}""").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("APPEAL_EXISTS"));
		}

		@Test
		@DisplayName("BG-1: W06 sanction rows name the user and the issuer, appeal rows the appellant")
		void rowsCarryNames() throws Exception {
			UUID userId = user();
			UUID issuer = user();
			UUID sanctionId = UUID.fromString(field(issueSuspension(userId, issuer), "$.id"));
			String appealBearer = SecurityConstants.BEARER_PREFIX + tokens.issueAppealToken(userId, sanctionId).value();
			String appealId = field(send(post("/api/v1/sanctions/{id}/appeal", sanctionId), appealBearer,
					"{\"statement\":\"Xin xem lại\"}")
				.andExpect(status().isCreated())
				.andReturn(), "$.id");
			String bearer = staff(UUID.randomUUID(), AdminRole.MODERATOR);

			read("/api/v1/admin/sanctions?userId=" + userId, bearer).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].id").value(sanctionId.toString()))
				.andExpect(jsonPath("$.items[0].userName").value("Người dùng"))
				.andExpect(jsonPath("$.items[0].issuedByName").value("Người dùng"));
			read("/api/v1/admin/appeals?limit=100", bearer).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[?(@.id == '" + appealId + "')].userName").value("Người dùng"));
		}

		@Test
		@DisplayName("UC-AD-05: another moderator lifts on appeal; the user can sign in again")
		void liftsOnAppeal() throws Exception {
			UUID userId = user();
			UUID issuer = UUID.randomUUID();
			UUID sanctionId = UUID.fromString(field(issueSuspension(userId, issuer), "$.id"));
			String appealBearer = SecurityConstants.BEARER_PREFIX + tokens.issueAppealToken(userId, sanctionId).value();
			String appealId = field(send(post("/api/v1/sanctions/{id}/appeal", sanctionId), appealBearer,
					"{\"statement\":\"Xin xem lại\"}")
				.andReturn(), "$.id");

			send(post("/api/v1/admin/appeals/{id}/claim", appealId), staff(issuer, AdminRole.MODERATOR),
					"{\"version\":0}")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("SAME_OPERATOR_FORBIDDEN"));
			String reviewer = staff(UUID.randomUUID(), AdminRole.MODERATOR);
			send(post("/api/v1/admin/appeals/{id}/claim", appealId), reviewer, "{\"version\":0}")
				.andExpect(status().isOk());
			send(post("/api/v1/admin/appeals/{id}/decision", appealId), reviewer, """
					{"version":1,"outcome":"SANCTION_LIFTED","note":"Đủ bằng chứng"}""").andExpect(status().isOk())
				.andExpect(jsonPath("$.sanction.status").value("LIFTED"));

			mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(phoneOf(userId), PASSWORD)))
				.andExpect(status().isOk());
		}

		@Test
		@DisplayName("BR-15: sanctioning a staff account is 403 ADMIN_TARGET_FORBIDDEN; 1/7/30 only (R24)")
		void guards() throws Exception {
			String bearer = staff(UUID.randomUUID(), AdminRole.MODERATOR);

			send(post("/api/v1/admin/sanctions"), bearer, """
					{"userId":"%s","type":"PERMANENT_BAN","reason":"x"}""".formatted(admin()))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ADMIN_TARGET_FORBIDDEN"));
			send(post("/api/v1/admin/sanctions"), bearer, """
					{"userId":"%s","type":"SUSPENSION","durationDays":3,"reason":"x"}""".formatted(user()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}

		@Test
		@DisplayName("plan R3: the sanctioned user's view names the report, never the reporter")
		void hidesReporter() throws Exception {
			UUID reporter = user();
			UUID seller = user();
			String reportId = createReport(reporter, listing(seller));
			String bearer = staff(UUID.randomUUID(), AdminRole.MODERATOR);
			send(post("/api/v1/admin/reports/{id}/claim", reportId), bearer, "{\"version\":0}");
			send(post("/api/v1/admin/reports/{id}/decision", reportId), bearer, """
					{"version":1,"outcome":"UPHELD","action":"WARN","reason":"Spam"}""").andExpect(status().isOk());

			String body = read("/api/v1/sanctions/mine", bearer(seller)).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].type").value("WARNING"))
				.andReturn()
				.getResponse()
				.getContentAsString();
			assertThat(body).doesNotContain(reporter.toString());
		}

	}

	@Nested
	@DisplayName("A35 / W07 disputes (FR-MD-03, FR-MD-04, FR-MD-07, plan D7)")
	class Disputes {

		private String openPaymentDispute(UUID buyer, UUID transactionId) throws Exception {
			return field(send(post("/api/v1/disputes"), bearer(buyer), """
					{"type":"TRANSACTION","transactionId":"%s","reasonCode":"NOT_AS_DESCRIBED",
					 "description":"Hàng lỗi"}""".formatted(transactionId)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("OPEN"))
				.andReturn(), "$.id");
		}

		@Test
		@DisplayName("201 OPEN and the ACCEPTED trade is held; a stranger gets 404; a second one is 409 DISPUTE_OPEN")
		void opens() throws Exception {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "ACCEPTED");

			String disputeId = openPaymentDispute(buyer, transactionId);

			assertThat(onHold(transactionId)).isTrue();
			read("/api/v1/disputes/{id}", bearer(user()), disputeId).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("DISPUTE_NOT_FOUND"));
			send(post("/api/v1/disputes"), bearer(seller),
					"""
							{"type":"TRANSACTION","transactionId":"%s","reasonCode":"OTHER","description":"x"}"""
						.formatted(transactionId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DISPUTE_OPEN"));
		}

		@Test
		@DisplayName("withdraw while OPEN resumes the trade (OPEN → WITHDRAWN)")
		void withdraws() throws Exception {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			String disputeId = openPaymentDispute(buyer, transactionId);

			send(post("/api/v1/disputes/{id}/withdraw", disputeId), bearer(buyer), "{}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("WITHDRAWN"));
			assertThat(onHold(transactionId)).isFalse();
		}

		@Test
		@DisplayName("D7: REFUND is a proposal; the proposer cannot approve; Finance approves and the trade is "
				+ "CANCELLED")
		void twoPersonRule() throws Exception {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			String disputeId = openPaymentDispute(buyer, transactionId);
			UUID moderatorId = UUID.randomUUID();
			String moderatorBearer = staff(moderatorId, AdminRole.MODERATOR);
			send(post("/api/v1/admin/disputes/{id}/claim", disputeId), moderatorBearer, "{\"version\":0}")
				.andExpect(status().isOk());

			send(post("/api/v1/admin/disputes/{id}/resolution", disputeId), moderatorBearer, """
					{"version":1,"outcome":"UPHELD","actions":["REFUND"],"note":"Hàng không đúng mô tả"}""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("IN_REVIEW"))
				.andExpect(jsonPath("$.proposal.actions[0]").value("REFUND"));
			send(post("/api/v1/admin/disputes/{id}/approve", disputeId), staff(moderatorId, AdminRole.SUPER_ADMIN),
					"{\"version\":2}")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("SAME_OPERATOR_FORBIDDEN"));
			send(post("/api/v1/admin/disputes/{id}/approve", disputeId), moderatorBearer, "{\"version\":2}")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
			String finance = staff(UUID.randomUUID(), AdminRole.FINANCE);
			read("/api/v1/admin/disputes?awaitingApproval=true", finance).andExpect(status().isOk());
			send(post("/api/v1/admin/disputes/{id}/approve", disputeId), finance, "{\"version\":2}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("RESOLVED_UPHELD"));

			assertThat(transactionStatus(transactionId)).isEqualTo("CANCELLED");
		}

		@Test
		@DisplayName("UI-G4 (UC-AD-06 step 3, D9): a moderator uploads a photo with the admin-web token and attaches "
				+ "it; W07 shows it with the parties' names (UI-G3)")
		void staffEvidencePhoto() throws Exception {
			UUID buyer = user();
			String disputeId = openPaymentDispute(buyer, transaction(buyer, user(), "ACCEPTED"));
			UUID moderatorId = admin();
			String bearer = staff(moderatorId, AdminRole.MODERATOR);
			send(post("/api/v1/admin/disputes/{id}/claim", disputeId), bearer, "{\"version\":0}")
				.andExpect(status().isOk());

			MvcResult ticket = send(post("/api/v1/evidence-images/upload-url"), bearer, """
					{"contentType":"image/jpeg","sizeBytes":2000}""").andExpect(status().isOk()).andReturn();
			String imageId = field(ticket, "$.imageId");
			String url = field(ticket, "$.uploadUrl");
			storage.simulateUpload(url.substring(url.indexOf(StorageKeyPrefixes.EVIDENCE_INCOMING), url.indexOf('?')),
					"image/jpeg", TestImages.jpeg(64, 48));
			send(post("/api/v1/evidence-images/{id}/complete", imageId), bearer, "{}").andExpect(status().isOk());
			send(post("/api/v1/admin/disputes/{id}/evidence", disputeId), bearer, """
					{"text":"Ảnh đối chiếu của kiểm duyệt viên","imageIds":["%s"]}""".formatted(imageId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence[?(@.submittedBy == '%s' && @.url)]".formatted(moderatorId)).exists());

			read("/api/v1/admin/disputes/{id}", bearer, disputeId).andExpect(status().isOk())
				.andExpect(jsonPath("$.raisedByName").value("Người dùng"))
				.andExpect(jsonPath("$.againstUserName").value("Người dùng"));
			read("/api/v1/admin/disputes?status=IN_REVIEW", bearer).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[?(@.id == '%s')].raisedByName".formatted(disputeId)).value("Người dùng"));
		}

		@Test
		@DisplayName("UC-AD-06 step 2: reading the transcript writes DISPUTE_TRANSCRIPT_VIEWED")
		void auditsTranscript() throws Exception {
			UUID buyer = user();
			String disputeId = openPaymentDispute(buyer, transaction(buyer, user(), "ACCEPTED"));

			read("/api/v1/admin/disputes/{id}/transcript", staff(UUID.randomUUID(), AdminRole.MODERATOR), disputeId)
				.andExpect(status().isOk());

			assertThat(auditRows("DISPUTE_TRANSCRIPT_VIEWED", disputeId)).isOne();
		}

	}

	@Nested
	@DisplayName("W05 User 360 (FR-MD-09, UC-AD-07)")
	class User360 {

		@Test
		@DisplayName("200 for a moderator; 404 USER_NOT_FOUND; FINANCE 403")
		void opens() throws Exception {
			UUID userId = user();
			String moderator = staff(UUID.randomUUID(), AdminRole.MODERATOR);

			read("/api/v1/admin/users/{id}/360", moderator, userId).andExpect(status().isOk())
				.andExpect(jsonPath("$.profile.id").value(userId.toString()));
			read("/api/v1/admin/users/{id}/360", moderator, UUID.randomUUID()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
			read("/api/v1/admin/users/{id}/360", staff(UUID.randomUUID(), AdminRole.FINANCE), userId)
				.andExpect(status().isForbidden());
		}

	}

}
