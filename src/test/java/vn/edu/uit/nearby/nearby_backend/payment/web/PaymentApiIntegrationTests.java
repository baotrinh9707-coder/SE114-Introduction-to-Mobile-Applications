package vn.edu.uit.nearby.nearby_backend.payment.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentTestSupport;
import vn.edu.uit.nearby.nearby_backend.payment.application.ReleaseService;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway.SandboxPaymentGateway;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.AdminTokens;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * The payment REST API: status codes, RFC 9457 bodies, Idempotency-Key, version, the
 * public callback endpoint and the Finance endpoints, along the A22-A25 and W08 flows.
 */
@IntegrationTest
class PaymentApiIntegrationTests extends PaymentTestSupport {

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	TokenService tokens;

	@Autowired
	ReleaseService releases;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@Nested
	@DisplayName("A22/A23 method, VietQR, Safe Payment (FP1, FP3, FP4)")
	class Paying {

		@Test
		@DisplayName("options -> choose SAFE_PAYMENT with the version -> start 201 with Location and total 510 000; "
				+ "the same Idempotency-Key replays the same payment")
		void safePayment() throws Exception {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);

			mvc.perform(as(buyer, get("/api/v1/transactions/{id}/payment-options", transaction)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.chosenMethod").value("CASH"))
				.andExpect(jsonPath("$.options", hasSize(3)))
				.andExpect(jsonPath("$.options[2].total").value(510_000));
			send(buyer, put("/api/v1/transactions/{id}/payment-method", transaction),
					Map.of("method", "SAFE_PAYMENT", "version", 0), null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.chosenMethod").value("SAFE_PAYMENT"));
			String key = UUID.randomUUID().toString();

			JsonNode started = read(send(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, key)
				.andExpect(status().isCreated())
				.andExpect(header().string(HttpHeaders.LOCATION, startsWith("/api/v1/payments/")))
				.andExpect(jsonPath("$.provider").value("SANDBOX"))
				.andExpect(jsonPath("$.amount").value(500_000))
				.andExpect(jsonPath("$.fee").value(10_000))
				.andExpect(jsonPath("$.total").value(510_000))
				.andExpect(jsonPath("$.paymentUrl").exists()));
			send(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, key)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.paymentId").value(started.get("paymentId").asString()));
			send(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_INITIATED"))
				.andExpect(jsonPath("$.paymentId").value(started.get("paymentId").asString()));
		}

		@Test
		@DisplayName("RFC 9457: 409 VERSION_CONFLICT, 403 ACCESS_DENIED, 404 for a stranger, 422 SAFE_PAYMENT_LIMIT, "
				+ "400 IDEMPOTENCY_KEY_REQUIRED, 400 VALIDATION_FAILED, 401 without a token")
		void errors() throws Exception {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			UUID cheap = acceptedTransaction(buyer, seller, 5_000);
			String path = "/api/v1/transactions/{id}/payment-method";

			send(buyer, put(path, transaction), Map.of("method", "CASH", "version", 3), null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
				.andExpect(jsonPath("$.status").value(409));
			send(seller, put(path, transaction), Map.of("method", "CASH", "version", 0), null)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
			mvc.perform(as(UUID.randomUUID(), get("/api/v1/transactions/{id}/payment-options", transaction)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
			send(buyer, put(path, cheap), Map.of("method", "SAFE_PAYMENT", "version", 0), null)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("SAFE_PAYMENT_LIMIT"));
			mvc.perform(as(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
			send(buyer, put(path, transaction), Map.of("method", "CASH"), null).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
			send(buyer, put(path, transaction), Map.of("method", "CARD", "version", 0), null)
				.andExpect(status().isBadRequest());
			mvc.perform(get("/api/v1/transactions/{id}/payment-options", transaction))
				.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("VietQR: 201 with the payload, memo, bank and masked account; the seller confirms; the buyer "
				+ "sees the receipt")
		void vietQr() throws Exception {
			payoutAccount(seller, Duration.ZERO);
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "BANK_TRANSFER_QR");

			JsonNode qr = read(send(buyer, post("/api/v1/transactions/{id}/payments/vietqr", transaction), null, null)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.memo", startsWith("HL-")))
				.andExpect(jsonPath("$.bankName").value("Vietcombank"))
				.andExpect(jsonPath("$.maskedAccountNumber").value("•••• 6789"))
				.andExpect(jsonPath("$.amount").value(500_000)));
			String paymentId = qr.get("paymentId").asString();

			send(buyer, post("/api/v1/payments/{id}/confirm-received", paymentId), null, null)
				.andExpect(status().isForbidden());
			send(seller, post("/api/v1/payments/{id}/confirm-received", paymentId), null, null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.status").value("CONFIRMED_BY_SELLER"))
				.andExpect(jsonPath("$.summary.role").value("PAYEE"));
			mvc.perform(as(buyer, get("/api/v1/payments/{id}", paymentId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.method").value("BANK_TRANSFER_QR"))
				.andExpect(jsonPath("$.sellerMaskedAccount").value("•••• 6789"))
				.andExpect(content().string(not(containsString(ACCOUNT_NUMBER + "\""))));
		}

	}

	@Nested
	@DisplayName("A25 history (FP9, FR-PM-10)")
	class History {

		@Test
		@DisplayName("FR-PM-10 acceptance: only the caller's payments, with amounts equal to the ledger; a "
				+ "stranger's receipt is 404")
		void onlyMine() throws Exception {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");
			JsonNode started = read(
					send(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, null));
			String paymentId = started.get("paymentId").asString();
			String order = gatewayOrderId(UUID.fromString(paymentId));
			sandboxPost(sandboxBody(order, "TXN-H-" + order, 510_000, "PAID")).andExpect(status().isOk());

			mvc.perform(as(buyer, get("/api/v1/payments").param("role", "PAYER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].status").value("SUCCEEDED_HELD"))
				.andExpect(jsonPath("$.items[0].total").value(510_000))
				.andExpect(jsonPath("$.hasMore").value(false));
			mvc.perform(as(seller, get("/api/v1/payments"))).andExpect(jsonPath("$.items[0].role").value("PAYEE"));
			mvc.perform(as(UUID.randomUUID(), get("/api/v1/payments"))).andExpect(jsonPath("$.items", hasSize(0)));
			mvc.perform(as(UUID.randomUUID(), get("/api/v1/payments/{id}", paymentId)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
			assertThat(balance(UUID.fromString(paymentId), "GATEWAY_CLEARING")).isEqualTo(510_000);
		}

	}

	@Nested
	@DisplayName("A24 payout account (FP2, FR-PM-02)")
	class PayoutAccounts {

		@Test
		@DisplayName("204 before any account; PUT with the password -> masked; 400 for a wrong password or bank")
		void saveAndRead() throws Exception {
			User user = registeredUser();
			UUID id = user.getId();

			mvc.perform(as(id, get("/api/v1/users/me/payout-account"))).andExpect(status().isNoContent());
			send(id, put("/api/v1/users/me/payout-account"),
					Map.of("bankBin", "970436", "accountNumber", "0123456789", "accountHolderName", "Nguyễn Văn A",
							"password", PASSWORD),
					null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.maskedAccountNumber").value("•••• 6789"))
				.andExpect(jsonPath("$.accountHolderName").value("NGUYEN VAN A"))
				.andExpect(content().string(not(containsString(ACCOUNT_NUMBER))));
			mvc.perform(as(id, get("/api/v1/users/me/payout-account")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.bankName").value("Vietcombank"));
			send(id, put("/api/v1/users/me/payout-account"),
					Map.of("bankBin", "970436", "accountNumber", "0123456789", "accountHolderName", "A", "password",
							"wrong"),
					null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INVALID"));
			send(id, put("/api/v1/users/me/payout-account"),
					Map.of("bankBin", "000000", "accountNumber", "0123456789", "accountHolderName", "A", "password",
							PASSWORD),
					null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_BANK"));
			mvc.perform(as(id, get("/api/v1/banks")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.bin == '970436')].shortName").value("Vietcombank"));
		}

	}

	@Nested
	@DisplayName("UC-PM-07 callback endpoint (FP5)")
	class Callbacks {

		@Test
		@DisplayName("public, no token: a signed callback is APPLIED then DUPLICATE; a forged one 401 REJECTED; an "
				+ "unknown provider 404; the VNPAY path without VNPAY keys is 404")
		void webhook() throws Exception {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");
			String paymentId = read(
					send(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, null))
				.get("paymentId")
				.asString();
			String order = gatewayOrderId(UUID.fromString(paymentId));
			String body = sandboxBody(order, "TXN-W-" + order, 510_000, "PAID");

			sandboxPost(body).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("APPLIED"));
			sandboxPost(body).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("DUPLICATE"));
			mvc.perform(post("/api/v1/payments/webhooks/sandbox").contentType(MediaType.APPLICATION_JSON)
				.header(SandboxPaymentGateway.SIGNATURE_HEADER, "00")
				.content(body)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.result").value("REJECTED"));
			mvc.perform(post("/api/v1/payments/webhooks/momo").content("{}")).andExpect(status().isNotFound());
			mvc.perform(get("/api/v1/payments/webhooks/vnpay").param("vnp_TxnRef", order))
				.andExpect(status().isNotFound());
			assertThat(paymentStatus(UUID.fromString(paymentId))).isEqualTo("SUCCEEDED_HELD");
		}

	}

	@Nested
	@DisplayName("W08 Finance (FP10, FR-AD-09)")
	class Finance {

		@Test
		@DisplayName("FR-AD-09, PM-W2: FINANCE only: lists, batch with Location, CSV masked, mark paid, one audit row per command")
		void finance() throws Exception {
			payoutAccount(seller, Duration.ZERO);
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");
			String paymentId = read(
					send(buyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, null))
				.get("paymentId")
				.asString();
			String order = gatewayOrderId(UUID.fromString(paymentId));
			sandboxPost(sandboxBody(order, "TXN-A-" + order, 510_000, "PAID"));
			setTransaction(transaction, "COMPLETED", false);
			releases.releaseForTransaction(transaction);
			UUID admin = UUID.randomUUID();

			mvc.perform(as(buyer, get("/api/v1/admin/payments")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
			mvc.perform(asAdmin(admin, get("/api/v1/admin/payments").param("status", "RELEASED")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[?(@.paymentId == '" + paymentId + "')]").exists());
			mvc.perform(asAdmin(admin, get("/api/v1/admin/refunds").param("status", "REFUND_FAILED")))
				.andExpect(status().isOk());
			JsonNode batch = read(mvc
				.perform(asAdmin(admin, post("/api/v1/admin/payouts/batches")).header(HeaderNames.IDEMPOTENCY_KEY,
						UUID.randomUUID().toString()))
				.andExpect(status().isCreated())
				.andExpect(header().string(HttpHeaders.LOCATION, startsWith("/api/v1/admin/payouts/batches/PB-"))));
			String ref = batch.get("batchRef").asString();
			mvc.perform(asAdmin(admin, get("/api/v1/admin/payouts/batches/{ref}/csv", ref)))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("•••• 6789")))
				.andExpect(content().string(not(containsString(ACCOUNT_NUMBER))));
			mvc.perform(asAdmin(admin, post("/api/v1/admin/payouts/batches/{ref}/mark-paid", ref))
				.header(HeaderNames.IDEMPOTENCY_KEY, UUID.randomUUID().toString())).andExpect(status().isOk());
			mvc.perform(asAdmin(admin, get("/api/v1/admin/payouts/batches/{ref}", "PB-NONE")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PAYOUT_BATCH_NOT_FOUND"));
			assertThat(journals(UUID.fromString(paymentId), "PAYOUT")).isOne();
			assertThat(jdbc.sql("SELECT action FROM audit_log WHERE target_id = :ref ORDER BY id")
				.param("ref", ref)
				.query(String.class)
				.list()).containsExactly("PAYOUT_BATCH_CREATED", "PAYOUT_MARKED_PAID");
		}

		@Test
		@DisplayName("BG-1, BG-3: payment rows carry buyer and seller names; batches are listed newest first with "
				+ "counts by status and a keyset cursor; a bad cursor is 400 INVALID_CURSOR")
		void namesAndBatchList() throws Exception {
			UUID namedBuyer = registeredUser().getId();
			UUID namedSeller = registeredUser().getId();
			payoutAccount(namedSeller, Duration.ZERO);
			UUID transaction = acceptedTransaction(namedBuyer, namedSeller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");
			String paymentId = read(
					send(namedBuyer, post("/api/v1/transactions/{id}/payments/safe", transaction), null, null))
				.get("paymentId")
				.asString();
			String order = gatewayOrderId(UUID.fromString(paymentId));
			sandboxPost(sandboxBody(order, "TXN-N-" + order, 510_000, "PAID"));
			setTransaction(transaction, "COMPLETED", false);
			releases.releaseForTransaction(transaction);
			UUID admin = UUID.randomUUID();
			String row = "$.items[?(@.paymentId == '" + paymentId + "')]";

			mvc.perform(asAdmin(admin, get("/api/v1/admin/payments")))
				.andExpect(status().isOk())
				.andExpect(jsonPath(row + ".buyerName").value("Người bán"))
				.andExpect(jsonPath(row + ".sellerName").value("Người bán"))
				.andExpect(jsonPath(row + ".buyerId").value(namedBuyer.toString()));
			String older = read(mvc
				.perform(asAdmin(admin, post("/api/v1/admin/payouts/batches")).header(HeaderNames.IDEMPOTENCY_KEY,
						UUID.randomUUID().toString()))
				.andExpect(status().isCreated())).get("batchRef").asString();
			payoutAccount(seller, Duration.ZERO);
			UUID second = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(second, "SAFE_PAYMENT");
			String secondPayment = read(
					send(buyer, post("/api/v1/transactions/{id}/payments/safe", second), null, null))
				.get("paymentId")
				.asString();
			String secondOrder = gatewayOrderId(UUID.fromString(secondPayment));
			sandboxPost(sandboxBody(secondOrder, "TXN-N-" + secondOrder, 510_000, "PAID"));
			setTransaction(second, "COMPLETED", false);
			releases.releaseForTransaction(second);
			String newer = read(mvc
				.perform(asAdmin(admin, post("/api/v1/admin/payouts/batches")).header(HeaderNames.IDEMPOTENCY_KEY,
						UUID.randomUUID().toString()))
				.andExpect(status().isCreated())).get("batchRef").asString();
			mvc.perform(asAdmin(admin, post("/api/v1/admin/payouts/batches/{ref}/mark-paid", older))
				.header(HeaderNames.IDEMPOTENCY_KEY, UUID.randomUUID().toString())).andExpect(status().isOk());

			JsonNode first = read(mvc.perform(asAdmin(admin, get("/api/v1/admin/payouts/batches").param("limit", "1")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].batchRef").value(newer))
				.andExpect(jsonPath("$.items[0].createdAt").exists())
				.andExpect(jsonPath("$.items[0].payoutCount").value(1))
				.andExpect(jsonPath("$.items[0].processingCount").value(1))
				.andExpect(jsonPath("$.items[0].paidCount").value(0))
				.andExpect(jsonPath("$.hasMore").value(true)));
			mvc.perform(asAdmin(admin,
					get("/api/v1/admin/payouts/batches").param("limit", "1")
						.param("cursor", first.get("nextCursor").asString())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].batchRef").value(older))
				.andExpect(jsonPath("$.items[0].paidCount").value(1))
				.andExpect(jsonPath("$.items[0].processingCount").value(0))
				.andExpect(jsonPath("$.items[0].failedCount").value(0));
			mvc.perform(asAdmin(admin, get("/api/v1/admin/payouts/batches").param("cursor", "not-a-cursor")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
		}

		@Test
		@DisplayName("FR-AD-02, PM-W2: MODERATOR and SUPPORT get 403; an ADMIN token without admin-web session gets 403 ADMIN_SESSION_REQUIRED")
		void otherRolesAreRefused() throws Exception {
			UUID staff = UUID.randomUUID();

			for (AdminRole role : new AdminRole[] { AdminRole.MODERATOR, AdminRole.SUPPORT }) {
				mvc.perform(get("/api/v1/admin/payments").header(HttpHeaders.AUTHORIZATION,
						AdminTokens.bearer(tokens, staff, role)))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
			}
			mvc.perform(get("/api/v1/admin/payments").header(HttpHeaders.AUTHORIZATION,
					"Bearer " + tokens.issueAccessToken(staff, Roles.ADMIN).value()))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ADMIN_SESSION_REQUIRED"));
			mvc.perform(get("/api/v1/admin/payments").header(HttpHeaders.AUTHORIZATION,
					AdminTokens.bearer(tokens, staff, AdminRole.SUPER_ADMIN)))
				.andExpect(status().isOk());
		}

	}

	private ResultActions sandboxPost(String body) throws Exception {
		return mvc.perform(post("/api/v1/payments/webhooks/sandbox").contentType(MediaType.APPLICATION_JSON)
			.header(SandboxPaymentGateway.SIGNATURE_HEADER, sandbox.sign(body.getBytes(StandardCharsets.UTF_8)))
			.content(body));
	}

	private ResultActions send(UUID user, MockHttpServletRequestBuilder request, Object body, String key)
			throws Exception {
		MockHttpServletRequestBuilder builder = as(user, request).header(HeaderNames.IDEMPOTENCY_KEY,
				key == null ? UUID.randomUUID().toString() : key);
		if (body != null) {
			builder = builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
		}
		return mvc.perform(builder);
	}

	private MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
		return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issueAccessToken(user, Roles.USER).value());
	}

	private MockHttpServletRequestBuilder asAdmin(UUID user, MockHttpServletRequestBuilder request) {
		return request.header(HttpHeaders.AUTHORIZATION, AdminTokens.bearer(tokens, user, AdminRole.FINANCE));
	}

	private JsonNode read(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

}
