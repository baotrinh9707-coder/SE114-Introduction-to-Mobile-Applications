package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGatewayRegistry;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentCode;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.SafePaymentPricing;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-PM-05 (FR-PM-04, FR-PM-12, A23): a PENDING Safe Payment of price + fee and the
 * provider's 15-minute payment page. The buyer enters card or wallet data only on the
 * provider's page; this backend never sees it. When the provider fails, nothing is kept
 * and the answer is 503 {@code GATEWAY_UNAVAILABLE}; cash and VietQR still work.
 */
@Service
public class SafePaymentService {

	private final TradeAccess trades;

	private final PaymentMethodService methods;

	private final PaymentRepository payments;

	private final PaymentGatewayRegistry gateways;

	private final PaymentParameters parameters;

	private final PaymentBook book;

	private final RandomGenerator random = new SecureRandom();

	SafePaymentService(TradeAccess trades, PaymentMethodService methods, PaymentRepository payments,
			PaymentGatewayRegistry gateways, PaymentParameters parameters, PaymentBook book) {
		this.trades = trades;
		this.methods = methods;
		this.payments = payments;
		this.gateways = gateways;
		this.parameters = parameters;
		this.book = book;
	}

	/**
	 * @param buyerIp the buyer's address, required by VNPAY
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * {@code SAFE_PAYMENT_LIMIT}
	 * @throws ConflictException {@code PAYMENT_ALREADY_INITIATED},
	 * {@code PAYMENT_METHOD_UNAVAILABLE}
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException
	 * {@code GATEWAY_UNAVAILABLE}
	 */
	@Transactional
	public Payment start(UUID buyerId, UUID transactionId, String buyerIp) {
		TransactionSnapshot transaction = trades.forPayingBuyer(transactionId, buyerId);
		methods.livePayment(transactionId).ifPresent(payment -> {
			throw PaymentMethodService.alreadyInitiated(payment);
		});
		SafePaymentPricing pricing = parameters.safePricing();
		pricing.requireAllowed(transaction.price());
		PaymentMethodService.requireAvailable(methods.optionsOf(transaction), PaymentMethod.SAFE_PAYMENT);
		VietQrService.requireChosen(transaction, PaymentMethod.SAFE_PAYMENT);
		PaymentGateway gateway = gateways.forNewPayment().orElseThrow();
		PaymentCode code = PaymentCode.random(random);
		Payment payment = insert(Payment.startSafe(
				new Payment.SafeStart(transactionId, buyerId, transaction.sellerId(), transaction.price(),
						pricing.feeFor(transaction.price()), gateway.provider(), code, parameters.linkTtl()),
				book.now()));
		String url = gateway.createOrder(new OrderRequest(code.value(), payment.totalAmount(),
				"Thanh toan don " + code.value(), buyerIp, payment.getCreatedAt(), payment.getExpiresAt()));
		payment.attachPaymentUrl(url, book.now());
		book.changed(payment);
		return payment;
	}

	private Payment insert(Payment payment) {
		try {
			return payments.saveAndFlush(payment);
		}
		catch (DataIntegrityViolationException ex) {
			throw new ConflictException(ErrorCodes.PAYMENT_ALREADY_INITIATED,
					"A payment is already in progress for this transaction.", Map.of());
		}
	}

}
