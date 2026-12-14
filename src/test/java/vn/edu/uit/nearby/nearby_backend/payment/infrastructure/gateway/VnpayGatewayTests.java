package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderQuery;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderStatus;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.Rejected;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.RefundCall;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * VNPAY adapter against signed fixture payloads and a stub HTTP server (PM-W4: no real
 * sandbox call is made here). The expected signatures are computed in this test with
 * {@code javax.crypto} straight from the mapping in the plan, independently of the
 * adapter: HMAC-SHA512 over the sorted {@code vnp_*} pairs with URL-encoded values, and
 * over the {@code |}-joined fields of querydr and refund.
 */
@DisplayName("VnpayGateway (tab:providers priority 1)")
class VnpayGatewayTests extends PaymentGatewayContractTests {

	static final String TMN = "NEARBY01";

	static final String SECRET = "SECRETKEYFORTESTSONLY0123456789AB";

	static final Instant NOW = Instant.parse("2026-12-01T03:00:00Z");

	private HttpServer server;

	private final AtomicReference<String> lastRequest = new AtomicReference<>();

	private final AtomicReference<String> nextResponse = new AtomicReference<>("{}");

	private VnpayGateway vnpay;

	@BeforeEach
	void startStub() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/merchant_webapi/api/transaction", exchange -> {
			lastRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = nextResponse.get().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
		vnpay = gatewayFor("http://127.0.0.1:" + server.getAddress().getPort() + "/merchant_webapi/api/transaction");
	}

	@AfterEach
	void stopStub() {
		server.stop(0);
	}

	static VnpayGateway gatewayFor(String apiUrl) {
		PaymentProperties.Vnpay settings = new PaymentProperties.Vnpay(TMN, SECRET,
				"https://sandbox.vnpayment.vn/paymentv2/vpcpay.html", apiUrl, "nearby://payment-result", "203.0.113.5",
				Duration.ofSeconds(2), true, List.of());
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(Duration.ofSeconds(2));
		return new VnpayGateway(settings, RestClient.builder().requestFactory(factory).build(),
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Override
	PaymentGateway gateway() {
		return vnpay;
	}

	@Override
	CallbackRequest signed(String orderId, long amountVnd, String transactionNo, boolean paid) {
		Map<String, String> fields = new TreeMap<>();
		fields.put("vnp_Amount", Long.toString(amountVnd * 100));
		fields.put("vnp_BankCode", "NCB");
		fields.put("vnp_OrderInfo", "Thanh toan don " + orderId);
		fields.put("vnp_PayDate", "20261201100500");
		fields.put("vnp_ResponseCode", paid ? "00" : "24");
		fields.put("vnp_TmnCode", TMN);
		fields.put("vnp_TransactionNo", transactionNo);
		fields.put("vnp_TransactionStatus", paid ? "00" : "02");
		fields.put("vnp_TxnRef", orderId);
		return ipn(fields, SECRET);
	}

	@Override
	CallbackRequest withAmountChangedAfterSigning(CallbackRequest signed, long amountVnd) {
		return new CallbackRequest("GET",
				signed.rawQuery().replace("vnp_Amount=" + TOTAL * 100, "vnp_Amount=" + amountVnd * 100), new byte[0],
				Map.of(), "203.0.113.9", NOW);
	}

	@Override
	CallbackRequest withForeignSignature(CallbackRequest signed) {
		Map<String, String> fields = new TreeMap<>(query(signed.rawQuery()));
		fields.remove("vnp_SecureHash");
		return ipn(fields, "ANOTHER-SECRET");
	}

	static CallbackRequest ipn(Map<String, String> fields, String secret) {
		String signedPart = fields.entrySet()
			.stream()
			.map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII))
			.collect(Collectors.joining("&"));
		return new CallbackRequest("GET",
				signedPart + "&vnp_SecureHashType=HmacSHA512&vnp_SecureHash=" + hmac512(secret, signedPart),
				new byte[0], Map.of(), "203.0.113.9", NOW);
	}

	static String hmac512(String secret, String data) {
		try {
			Mac mac = Mac.getInstance("HmacSHA512");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
			return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	static Map<String, String> query(String raw) {
		Map<String, String> fields = new LinkedHashMap<>();
		for (String pair : raw.split("&")) {
			int eq = pair.indexOf('=');
			fields.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
		}
		return fields;
	}

	@Test
	@DisplayName("HMAC-SHA512 matches RFC 4231 test case 2")
	void hmacReference() {
		assertThat(Hmac.hex(Hmac.SHA512, "Jefe", "what do ya want for nothing?")).isEqualTo(
				"164b7a7bfcf819e2e395fbe73b56e0a387bd64222e831fd610270cd7ea2505549758bf75c05a994a6d034f65f8f0e6fd"
						+ "caeab1a34d4a6b4b636e070a38bce737");
		assertThat(Hmac.matches("ABCD", "abcd")).isTrue();
		assertThat(Hmac.matches("abcd", null)).isFalse();
	}

	@Nested
	@DisplayName("payment URL (UC-PM-05 step 4)")
	class PaymentUrl {

		@Test
		@DisplayName("amount × 100, our code as vnp_TxnRef, GMT+7 times 15 minutes apart, signed over the sorted "
				+ "pairs")
		void signedUrl() {
			String url = vnpay.createOrder(new OrderRequest(ORDER, TOTAL, "Thanh toan don " + ORDER, "198.51.100.7",
					NOW, NOW.plus(Duration.ofMinutes(15))));

			assertThat(url).startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?");
			String raw = url.substring(url.indexOf('?') + 1);
			Map<String, String> fields = query(raw);
			assertThat(fields).containsEntry("vnp_Amount", "51000000")
				.containsEntry("vnp_TxnRef", ORDER)
				.containsEntry("vnp_TmnCode", TMN)
				.containsEntry("vnp_Command", "pay")
				.containsEntry("vnp_CurrCode", "VND")
				.containsEntry("vnp_CreateDate", "20261201100000")
				.containsEntry("vnp_ExpireDate", "20261201101500")
				.containsEntry("vnp_IpAddr", "198.51.100.7")
				.containsEntry("vnp_ReturnUrl", "nearby://payment-result");
			String signedPart = raw.substring(0, raw.indexOf("&vnp_SecureHash="));
			assertThat(fields.get("vnp_SecureHash")).isEqualTo(hmac512(SECRET, signedPart));
			assertThat(List.copyOf(fields.keySet()).subList(0, fields.size() - 1)).isSorted();
		}

	}

	@Nested
	@DisplayName("IPN (UC-PM-07)")
	class Ipn {

		@Test
		@DisplayName("the signed vnp_PayDate is read as GMT+7")
		void payDate() {
			assertThat(verified(vnpay.parseCallback(signed(ORDER, TOTAL, "14000001", true))).paidAt())
				.isEqualTo(Instant.parse("2026-12-01T03:05:00Z"));
		}

		@Test
		@DisplayName("another terminal, no signature, or an unconfigured adapter: rejected")
		void rejected() {
			Map<String, String> fields = new TreeMap<>(query(signed(ORDER, TOTAL, "1", true).rawQuery()));
			fields.remove("vnp_SecureHash");
			fields.remove("vnp_SecureHashType");
			fields.put("vnp_TmnCode", "OTHER");

			assertThat(vnpay.parseCallback(ipn(fields, SECRET))).isInstanceOf(Rejected.class);
			assertThat(
					vnpay.parseCallback(new CallbackRequest("GET", "vnp_TxnRef=X", new byte[0], Map.of(), null, NOW)))
				.isInstanceOf(Rejected.class);
			assertThat(vnpay.parseCallback(new CallbackRequest("GET", null, new byte[0], Map.of(), null, NOW)))
				.isInstanceOf(Rejected.class);
			VnpayGateway unconfigured = new VnpayGateway(new PaymentProperties.Vnpay(null, null, "p", "a", "r", "ip",
					Duration.ofSeconds(1), true, List.of()), RestClient.create(), Clock.systemUTC());
			assertThat(unconfigured.isConfigured()).isFalse();
			assertThat(unconfigured.parseCallback(signed(ORDER, TOTAL, "1", true))).isInstanceOf(Rejected.class);
		}

		@Test
		@DisplayName("VNPAY's reply codes: 00 confirmed, 02 already confirmed, 01 not found, 04 amount, 97 "
				+ "signature, 99 other")
		void replies() {
			assertThat(vnpay.reply(CallbackOutcome.APPLIED).body())
				.isEqualTo("{\"RspCode\":\"00\",\"Message\":\"Confirm Success\"}");
			assertThat(vnpay.reply(CallbackOutcome.DUPLICATE).body()).contains("\"02\"");
			assertThat(vnpay.reply(CallbackOutcome.IGNORED).body()).contains("\"02\"");
			assertThat(vnpay.reply(CallbackOutcome.ORDER_NOT_FOUND).body()).contains("\"01\"");
			assertThat(vnpay.reply(CallbackOutcome.AMOUNT_MISMATCH).body()).contains("\"04\"");
			assertThat(vnpay.reply(CallbackOutcome.INVALID_SIGNATURE).body()).contains("\"97\"");
			assertThat(vnpay.reply(CallbackOutcome.ERROR).body()).contains("\"99\"");
			assertThat(vnpay.reply(CallbackOutcome.ERROR).httpStatus()).isEqualTo(200);
		}

	}

	@Nested
	@DisplayName("querydr (FR-PM-05 status query)")
	class QueryDr {

		@Test
		@DisplayName("signed over requestId|version|command|tmnCode|txnRef|transactionDate|createDate|ipAddr|"
				+ "orderInfo; 00/00 is PAID with the amount / 100")
		void paid() {
			nextResponse
				.set("{\"vnp_ResponseCode\":\"00\",\"vnp_TransactionStatus\":\"00\",\"vnp_Amount\":\"51000000\","
						+ "\"vnp_TransactionNo\":\"14000001\"}");

			OrderStatus status = vnpay.queryOrder(new OrderQuery(ORDER, NOW.minusSeconds(600), null));

			assertThat(status).isEqualTo(new OrderStatus(OrderStatus.State.PAID, "14000001", TOTAL, null));
			JsonNode sent = JsonMapper.builder().build().readTree(lastRequest.get());
			assertThat(sent.get("vnp_Command").asString()).isEqualTo("querydr");
			assertThat(sent.get("vnp_TransactionDate").asString()).isEqualTo("20261201095000");
			String signedPart = String.join("|", sent.get("vnp_RequestId").asString(), "2.1.0", "querydr", TMN, ORDER,
					"20261201095000", "20261201100000", "203.0.113.5", sent.get("vnp_OrderInfo").asString());
			assertThat(sent.get("vnp_SecureHash").asString()).isEqualTo(hmac512(SECRET, signedPart));
		}

		@Test
		@DisplayName("91 is NOT_FOUND, status 01 PENDING, another status FAILED, another code GATEWAY_UNAVAILABLE")
		void otherAnswers() {
			OrderQuery query = new OrderQuery(ORDER, NOW, null);
			nextResponse.set("{\"vnp_ResponseCode\":\"91\"}");
			assertThat(vnpay.queryOrder(query).state()).isEqualTo(OrderStatus.State.NOT_FOUND);
			nextResponse.set("{\"vnp_ResponseCode\":\"00\",\"vnp_TransactionStatus\":\"01\"}");
			assertThat(vnpay.queryOrder(query).state()).isEqualTo(OrderStatus.State.PENDING);
			nextResponse
				.set("{\"vnp_ResponseCode\":\"00\",\"vnp_TransactionStatus\":\"02\",\"vnp_TransactionNo\":\"9\"}");
			assertThat(vnpay.queryOrder(query)).isEqualTo(new OrderStatus(OrderStatus.State.FAILED, "9", null, "02"));
			nextResponse.set("{\"vnp_ResponseCode\":\"99\"}");
			assertThatThrownBy(() -> vnpay.queryOrder(query)).isInstanceOf(ServiceUnavailableException.class);
		}

		@Test
		@DisplayName("the provider unreachable: 503 GATEWAY_UNAVAILABLE")
		void unreachable() {
			server.stop(0);

			assertThatThrownBy(() -> vnpay.queryOrder(new OrderQuery(ORDER, NOW, null)))
				.isInstanceOf(ServiceUnavailableException.class)
				.satisfies(ex -> assertThat(((ServiceUnavailableException) ex).getCode())
					.isEqualTo("GATEWAY_UNAVAILABLE"));
		}

	}

	@Nested
	@DisplayName("refund (FR-PM-08, vnp_TransactionType = 02)")
	class Refunds {

		private final RefundCall call = new RefundCall(ORDER, "14000001", TOTAL, NOW.minusSeconds(3600), "R1",
				"system");

		@Test
		@DisplayName("a full refund of total × 100, signed over the 13 fields; 00 is DONE")
		void done() {
			nextResponse.set("{\"vnp_ResponseCode\":\"00\",\"vnp_TransactionNo\":\"14000099\"}");

			RefundAttempt attempt = vnpay.refund(call);

			assertThat(attempt).isEqualTo(RefundAttempt.done("14000099"));
			JsonNode sent = JsonMapper.builder().build().readTree(lastRequest.get());
			assertThat(sent.get("vnp_TransactionType").asString()).isEqualTo("02");
			assertThat(sent.get("vnp_Amount").asString()).isEqualTo("51000000");
			String signedPart = String.join("|", sent.get("vnp_RequestId").asString(), "2.1.0", "refund", TMN, "02",
					ORDER, "51000000", "14000001", "20261201090000", "system", "20261201100000", "203.0.113.5",
					sent.get("vnp_OrderInfo").asString());
			assertThat(sent.get("vnp_SecureHash").asString()).isEqualTo(hmac512(SECRET, signedPart));
		}

		@Test
		@DisplayName("94 is in progress (no attempt used), 95 and others are failed attempts, unreachable too")
		void otherAnswers() {
			nextResponse.set("{\"vnp_ResponseCode\":\"94\"}");
			assertThat(vnpay.refund(call).outcome()).isEqualTo(RefundAttempt.Outcome.IN_PROGRESS);
			nextResponse.set("{\"vnp_ResponseCode\":\"95\"}");
			assertThat(vnpay.refund(call)).isEqualTo(RefundAttempt.failed("95"));
			nextResponse.set("{}");
			assertThat(vnpay.refund(call)).isEqualTo(RefundAttempt.failed("NO_RESPONSE_CODE"));
			server.stop(0);
			assertThat(vnpay.refund(call)).isEqualTo(RefundAttempt.failed("GATEWAY_UNAVAILABLE"));
		}

	}

}
