package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * VNPAY (priority 1 of SRS {@code tab:providers}), mapped from the public sandbox pages
 * (plan "VNPAY: mapping"): every message is signed with HMAC-SHA512 over the
 * {@code vnp_*} fields sorted by name, as {@code name=value} with URL-encoded values
 * joined by {@code &} (the merchant sample); querydr and refund sign a {@code |}-joined
 * list of fields. Amounts are VND × 100. Times are GMT+7 {@code yyyyMMddHHmmss}.
 * Responses of querydr and refund are read over TLS from the configured host; their own
 * checksum is not checked in R1 (plan DEC-PM-12).
 */
public class VnpayGateway implements PaymentGateway {

	static final String VERSION = "2.1.0";

	static final String SECURE_HASH = "vnp_SecureHash";

	static final String SECURE_HASH_TYPE = "vnp_SecureHashType";

	static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

	static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

	private static final Logger log = LoggerFactory.getLogger(VnpayGateway.class);

	private static final String SUCCESS = "00";

	private static final String PENDING_STATUS = "01";

	private static final String ORDER_NOT_FOUND = "91";

	private static final String REFUND_IN_PROGRESS = "94";

	private static final String FULL_REFUND = "02";

	private static final int VND_UNIT = 100;

	private final PaymentProperties.Vnpay settings;

	private final RestClient client;

	private final Clock clock;

	public VnpayGateway(PaymentProperties.Vnpay settings, RestClient client, Clock clock) {
		this.settings = settings;
		this.client = client;
		this.clock = clock;
	}

	@Override
	public String provider() {
		return PaymentProperties.VNPAY;
	}

	@Override
	public boolean isConfigured() {
		return notBlank(settings.tmnCode()) && notBlank(settings.hashSecret());
	}

	/**
	 * No call leaves the machine: the payment URL is built and signed here.
	 */
	@Override
	public String createOrder(OrderRequest request) {
		SortedMap<String, String> fields = new TreeMap<>();
		fields.put("vnp_Version", VERSION);
		fields.put("vnp_Command", "pay");
		fields.put("vnp_TmnCode", settings.tmnCode());
		fields.put("vnp_Amount", Long.toString(request.totalVnd() * VND_UNIT));
		fields.put("vnp_CurrCode", "VND");
		fields.put("vnp_TxnRef", request.orderId());
		fields.put("vnp_OrderInfo", request.description());
		fields.put("vnp_OrderType", "other");
		fields.put("vnp_Locale", "vn");
		fields.put("vnp_ReturnUrl", settings.returnUrl());
		fields.put("vnp_IpAddr", request.buyerIp());
		fields.put("vnp_CreateDate", format(request.createdAt()));
		fields.put("vnp_ExpireDate", format(request.expiresAt()));
		String query = encodedPairs(fields);
		return settings.payUrl() + "?" + query + "&" + SECURE_HASH + "=" + sign(query);
	}

	@Override
	public CallbackVerdict parseCallback(CallbackRequest request) {
		Map<String, String> fields = decode(request.rawQuery());
		String transactionNo = fields.get("vnp_TransactionNo");
		String txnRef = fields.get("vnp_TxnRef");
		String eventId = txnRef == null ? null : txnRef + ":" + transactionNo;
		String givenHash = fields.get(SECURE_HASH);
		SortedMap<String, String> signed = new TreeMap<>(fields);
		signed.remove(SECURE_HASH);
		signed.remove(SECURE_HASH_TYPE);
		if (!isConfigured() || signed.isEmpty() || !Hmac.matches(sign(encodedPairs(signed)), givenHash)) {
			return new Rejected("INVALID_SIGNATURE", eventId);
		}
		if (!settings.tmnCode().equals(signed.get("vnp_TmnCode")) || txnRef == null || transactionNo == null) {
			return new Rejected("NOT_OUR_TERMINAL", eventId);
		}
		try {
			long amountVnd = Long.parseLong(signed.get("vnp_Amount")) / VND_UNIT;
			boolean paid = SUCCESS.equals(signed.get("vnp_ResponseCode"))
					&& SUCCESS.equals(signed.get("vnp_TransactionStatus"));
			return new Verified(new CallbackEvent(eventId,
					paid ? CallbackEvent.Kind.PAYMENT_SUCCESS : CallbackEvent.Kind.PAYMENT_FAILED, txnRef, amountVnd,
					transactionNo, paid ? null : signed.get("vnp_ResponseCode"), parse(signed.get("vnp_PayDate"))));
		}
		catch (NumberFormatException ex) {
			return new Rejected("MALFORMED", eventId);
		}
	}

	/**
	 * VNPAY's IPN contract: 00 confirmed, 02 already confirmed, 01 order not found, 04
	 * invalid amount, 97 invalid signature, 99 other error; 01, 04, 97 and 99 make VNPAY
	 * call again, up to 10 times 5 minutes apart.
	 */
	@Override
	public CallbackReply reply(CallbackOutcome outcome) {
		String body = switch (outcome) {
			case APPLIED -> rsp("00", "Confirm Success");
			case DUPLICATE, IGNORED -> rsp("02", "Order already confirmed");
			case ORDER_NOT_FOUND -> rsp("01", "Order not found");
			case AMOUNT_MISMATCH -> rsp("04", "Invalid amount");
			case INVALID_SIGNATURE -> rsp("97", "Invalid signature");
			case ERROR -> rsp("99", "Unknow error");
		};
		return new CallbackReply(200, body);
	}

	@Override
	public OrderStatus queryOrder(OrderQuery query) {
		Map<String, String> body = new LinkedHashMap<>();
		String requestId = requestId();
		String createDate = format(clock.instant());
		String orderInfo = "Query " + query.orderId();
		String transactionDate = format(query.createdAt());
		body.put("vnp_RequestId", requestId);
		body.put("vnp_Version", VERSION);
		body.put("vnp_Command", "querydr");
		body.put("vnp_TmnCode", settings.tmnCode());
		body.put("vnp_TxnRef", query.orderId());
		body.put("vnp_OrderInfo", orderInfo);
		body.put("vnp_TransactionDate", transactionDate);
		body.put("vnp_CreateDate", createDate);
		body.put("vnp_IpAddr", settings.serverIp());
		body.put(SECURE_HASH, sign(String.join("|", requestId, VERSION, "querydr", settings.tmnCode(), query.orderId(),
				transactionDate, createDate, settings.serverIp(), orderInfo)));
		Map<String, Object> response = post(body);
		String responseCode = string(response, "vnp_ResponseCode");
		if (ORDER_NOT_FOUND.equals(responseCode)) {
			return new OrderStatus(OrderStatus.State.NOT_FOUND, null, null, null);
		}
		if (!SUCCESS.equals(responseCode)) {
			throw unavailable("querydr answered " + responseCode);
		}
		String status = string(response, "vnp_TransactionStatus");
		String transactionNo = string(response, "vnp_TransactionNo");
		if (SUCCESS.equals(status)) {
			return new OrderStatus(OrderStatus.State.PAID, transactionNo,
					Long.parseLong(string(response, "vnp_Amount")) / VND_UNIT, null);
		}
		if (PENDING_STATUS.equals(status)) {
			return new OrderStatus(OrderStatus.State.PENDING, null, null, null);
		}
		return new OrderStatus(OrderStatus.State.FAILED, transactionNo, null, status);
	}

	/**
	 * A full refund ({@code vnp_TransactionType = 02}). 94 means a refund of the order is
	 * already in progress; any other code than 00 is a failed attempt.
	 */
	@Override
	public RefundAttempt refund(RefundCall call) {
		Map<String, String> body = new LinkedHashMap<>();
		String requestId = requestId();
		String createDate = format(clock.instant());
		String amount = Long.toString(call.amountVnd() * VND_UNIT);
		String transactionDate = format(call.paymentCreatedAt());
		String orderInfo = "Hoan tien " + call.orderId();
		body.put("vnp_RequestId", requestId);
		body.put("vnp_Version", VERSION);
		body.put("vnp_Command", "refund");
		body.put("vnp_TmnCode", settings.tmnCode());
		body.put("vnp_TransactionType", FULL_REFUND);
		body.put("vnp_TxnRef", call.orderId());
		body.put("vnp_Amount", amount);
		body.put("vnp_OrderInfo", orderInfo);
		body.put("vnp_TransactionNo", call.gatewayTxnId());
		body.put("vnp_TransactionDate", transactionDate);
		body.put("vnp_CreateBy", call.requestedBy());
		body.put("vnp_CreateDate", createDate);
		body.put("vnp_IpAddr", settings.serverIp());
		body.put(SECURE_HASH,
				sign(String.join("|", requestId, VERSION, "refund", settings.tmnCode(), FULL_REFUND, call.orderId(),
						amount, call.gatewayTxnId(), transactionDate, call.requestedBy(), createDate,
						settings.serverIp(), orderInfo)));
		Map<String, Object> response;
		try {
			response = post(body);
		}
		catch (ServiceUnavailableException ex) {
			return RefundAttempt.failed(ErrorCodes.GATEWAY_UNAVAILABLE);
		}
		String responseCode = string(response, "vnp_ResponseCode");
		if (SUCCESS.equals(responseCode)) {
			return RefundAttempt.done(string(response, "vnp_TransactionNo"));
		}
		if (REFUND_IN_PROGRESS.equals(responseCode)) {
			return RefundAttempt.inProgress(null);
		}
		return RefundAttempt.failed(responseCode == null ? "NO_RESPONSE_CODE" : responseCode);
	}

	String sign(String data) {
		return Hmac.hex(Hmac.SHA512, settings.hashSecret(), data);
	}

	/**
	 * {@code name=value} pairs sorted by name with URL-encoded values (US-ASCII), the
	 * string VNPAY signs.
	 */
	static String encodedPairs(SortedMap<String, String> fields) {
		return fields.entrySet()
			.stream()
			.filter(entry -> notBlank(entry.getValue()))
			.map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
			.collect(Collectors.joining("&"));
	}

	static String format(Instant instant) {
		return TIME.format(LocalDateTime.ofInstant(instant, VIETNAM));
	}

	private static @Nullable Instant parse(@Nullable String vnpTime) {
		if (vnpTime == null) {
			return null;
		}
		try {
			return LocalDateTime.parse(vnpTime, TIME).atZone(VIETNAM).toInstant();
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	private static Map<String, String> decode(@Nullable String rawQuery) {
		Map<String, String> fields = new TreeMap<>();
		if (rawQuery == null || rawQuery.isBlank()) {
			return fields;
		}
		for (String pair : rawQuery.split("&")) {
			int equals = pair.indexOf('=');
			if (equals > 0) {
				String name = URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8);
				if (name.startsWith("vnp_")) {
					fields.put(name, URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
				}
			}
		}
		return fields;
	}

	private Map<String, Object> post(Map<String, String> body) {
		try {
			Map<String, Object> response = client.post()
				.uri(settings.apiUrl())
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.retrieve()
				.body(new ParameterizedTypeReference<Map<String, Object>>() {
				});
			if (response == null) {
				throw unavailable("empty response");
			}
			return response;
		}
		catch (RestClientException ex) {
			log.warn("VNPAY {} failed: {}", body.get("vnp_Command"), ex.getMessage());
			throw unavailable(ex.getMessage());
		}
	}

	private static ServiceUnavailableException unavailable(String why) {
		return new ServiceUnavailableException(ErrorCodes.GATEWAY_UNAVAILABLE,
				"The payment provider is unavailable; try again later or pay in cash or by VietQR (" + why + ").");
	}

	private static @Nullable String string(Map<String, Object> response, String key) {
		Object value = response.get(key);
		return value == null ? null : value.toString();
	}

	private static String rsp(String code, String message) {
		return "{\"RspCode\":\"" + code + "\",\"Message\":\"" + message + "\"}";
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.US_ASCII);
	}

	private static String requestId() {
		return UUID.randomUUID().toString().replace("-", "");
	}

	private static boolean notBlank(@Nullable String value) {
		return value != null && !value.isBlank();
	}

}
