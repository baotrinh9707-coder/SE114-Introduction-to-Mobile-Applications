package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGatewayRegistry;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.SafePaymentPricing;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionPaymentStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-PM-01 (FR-PM-01, FR-PM-12; screens A22, A23): which methods the buyer may pick and
 * why the others are off, and the choice itself. CASH is the default; a free item has no
 * payment (BR-09); VietQR needs the seller's payout account; Safe Payment needs a price
 * inside the limits and a provider. Changing the method voids an issued QR; once a Safe
 * Payment is PENDING or held the method is fixed.
 */
@Service
public class PaymentMethodService {

	static final String FREE_ITEM = "FREE_ITEM";

	static final String NO_PAYOUT_ACCOUNT = "SELLER_HAS_NO_PAYOUT_ACCOUNT";

	static final String OUTSIDE_LIMITS = "OUTSIDE_SAFE_PAYMENT_LIMITS";

	static final String NO_PROVIDER = "NO_PROVIDER_AVAILABLE";

	private final TradeAccess trades;

	private final PaymentRepository payments;

	private final PayoutAccountRepository accounts;

	private final PaymentGatewayRegistry gateways;

	private final PaymentParameters parameters;

	private final TransactionPaymentStatus transactionPaymentStatus;

	private final PaymentBook book;

	PaymentMethodService(TradeAccess trades, PaymentRepository payments, PayoutAccountRepository accounts,
			PaymentGatewayRegistry gateways, PaymentParameters parameters,
			TransactionPaymentStatus transactionPaymentStatus, PaymentBook book) {
		this.trades = trades;
		this.payments = payments;
		this.accounts = accounts;
		this.gateways = gateways;
		this.parameters = parameters;
		this.transactionPaymentStatus = transactionPaymentStatus;
		this.book = book;
	}

	@Transactional(readOnly = true)
	public PaymentOptions options(UUID userId, UUID transactionId) {
		return optionsOf(trades.forParty(transactionId, userId));
	}

	/**
	 * @throws ConflictException {@code PAYMENT_METHOD_UNAVAILABLE} with {@code reason},
	 * {@code PAYMENT_ALREADY_INITIATED} with {@code paymentId}
	 */
	@Transactional
	public PaymentOptions choose(UUID buyerId, UUID transactionId, PaymentMethod method, long expectedVersion) {
		TransactionSnapshot transaction = trades.forPayingBuyer(transactionId, buyerId);
		Optional<Payment> live = livePayment(transactionId);
		live.filter(payment -> payment.getStatus() != PaymentStatus.QR_ISSUED).ifPresent(payment -> {
			throw alreadyInitiated(payment);
		});
		requireAvailable(optionsOf(transaction), method);
		transactionPaymentStatus.recordMethod(transactionId, buyerId, method.name(), expectedVersion);
		live.filter(payment -> method != PaymentMethod.BANK_TRANSFER_QR).ifPresent(qr -> {
			payments.findLockedById(qr.getId()).ifPresent(locked -> {
				locked.voidQr(book.now());
				book.changed(locked);
			});
		});
		return optionsOf(trades.forParty(transactionId, buyerId));
	}

	PaymentOptions optionsOf(TransactionSnapshot transaction) {
		long price = transaction.price();
		Optional<Payment> live = livePayment(transaction.id());
		boolean locked = live.map(payment -> payment.getStatus() != PaymentStatus.QR_ISSUED).orElse(false);
		if (price == 0) {
			return new PaymentOptions(transaction.id(), transaction.version(), PaymentMethod.CASH, price, locked,
					live.map(Payment::getId).orElse(null), transaction.paymentStatus(),
					List.of(new PaymentOption(PaymentMethod.CASH, false, FREE_ITEM, price, 0, price, null),
							new PaymentOption(PaymentMethod.BANK_TRANSFER_QR, false, FREE_ITEM, price, 0, price, null),
							new PaymentOption(PaymentMethod.SAFE_PAYMENT, false, FREE_ITEM, price, 0, price, null)));
		}
		boolean sellerHasAccount = accounts.findActiveByUserId(transaction.sellerId()).isPresent();
		SafePaymentPricing pricing = parameters.safePricing();
		Optional<PaymentGateway> provider = gateways.forNewPayment();
		String safeReason = !pricing.allows(price) ? OUTSIDE_LIMITS : provider.isEmpty() ? NO_PROVIDER : null;
		long fee = pricing.feeFor(price);
		return new PaymentOptions(transaction.id(), transaction.version(),
				PaymentMethod.valueOf(transaction.paymentMethod()), price, locked,
				live.map(Payment::getId).orElse(null), transaction.paymentStatus(),
				List.of(new PaymentOption(PaymentMethod.CASH, true, null, price, 0, price, null),
						new PaymentOption(PaymentMethod.BANK_TRANSFER_QR, sellerHasAccount,
								sellerHasAccount ? null : NO_PAYOUT_ACCOUNT, price, 0, price, null),
						new PaymentOption(PaymentMethod.SAFE_PAYMENT, safeReason == null, safeReason, price, fee,
								price + fee, provider.map(PaymentGateway::provider).orElse(null))));
	}

	Optional<Payment> livePayment(UUID transactionId) {
		return payments.findIdByTransactionInStatus(transactionId, PaymentStatus.liveStatuses())
			.flatMap(payments::findById);
	}

	static ConflictException alreadyInitiated(Payment payment) {
		return new ConflictException(ErrorCodes.PAYMENT_ALREADY_INITIATED,
				"A payment is already in progress for this transaction.",
				Map.of("paymentId", payment.getId().toString(), "status", payment.getStatus().name()));
	}

	/**
	 * FR-PM-12: Safe Payment outside the limits is 422 {@code SAFE_PAYMENT_LIMIT} even
	 * when called directly; any other unavailable method is 409.
	 */
	static void requireAvailable(PaymentOptions options, PaymentMethod method) {
		PaymentOption option = options.options()
			.stream()
			.filter(candidate -> candidate.method() == method)
			.findFirst()
			.orElseThrow();
		if (option.enabled()) {
			return;
		}
		if (OUTSIDE_LIMITS.equals(option.disabledReason())) {
			throw new UnprocessableRequestException(ErrorCodes.SAFE_PAYMENT_LIMIT,
					"Safe Payment is not available for this price.", Map.of("reason", OUTSIDE_LIMITS));
		}
		throw new ConflictException(ErrorCodes.PAYMENT_METHOD_UNAVAILABLE, "This payment method is not available.",
				Map.of("method", method.name(), "reason", String.valueOf(option.disabledReason())));
	}

	/**
	 * What A22/A23 shows: the chosen method, the price, and each method with its fee and
	 * total or the reason it is off.
	 *
	 * @param methodLocked a Safe Payment is PENDING or held: the method cannot change
	 * @param livePaymentId the QR_ISSUED, PENDING or SUCCEEDED_HELD payment, if any
	 */
	@Schema(name = "PaymentOptions")
	public record PaymentOptions(UUID transactionId, long transactionVersion, PaymentMethod chosenMethod, long price,
			boolean methodLocked, @Nullable UUID livePaymentId, String paymentStatus, List<PaymentOption> options) {

	}

	/**
	 * @param disabledReason FREE_ITEM, SELLER_HAS_NO_PAYOUT_ACCOUNT,
	 * OUTSIDE_SAFE_PAYMENT_LIMITS or NO_PROVIDER_AVAILABLE; null when enabled
	 * @param provider the provider a Safe Payment would use
	 */
	@Schema(name = "PaymentOption")
	public record PaymentOption(PaymentMethod method, boolean enabled, @Nullable String disabledReason, long price,
			long fee, long total, @Nullable String provider) {

	}

}
