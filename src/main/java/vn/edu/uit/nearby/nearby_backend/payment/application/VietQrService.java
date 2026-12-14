package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.payment.TransferConfirmed;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentCode;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.VietQrPayload;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-PM-03 and UC-PM-04 (FR-PM-03, A23): a dynamic VietQR to the seller's account built
 * locally, and the seller's "Đã nhận tiền". The platform never holds this money (BR-10),
 * so nothing goes to the ledger; if the seller never confirms, the transaction still
 * completes (FR-TX-08).
 */
@Service
public class VietQrService {

	private final TradeAccess trades;

	private final PaymentMethodService methods;

	private final PaymentRepository payments;

	private final PayoutAccountRepository accounts;

	private final PayoutAccountKey key;

	private final PaymentBook book;

	private final ApplicationEventPublisher events;

	private final RandomGenerator random;

	VietQrService(TradeAccess trades, PaymentMethodService methods, PaymentRepository payments,
			PayoutAccountRepository accounts, PayoutAccountKey key, PaymentBook book,
			ApplicationEventPublisher events) {
		this.trades = trades;
		this.methods = methods;
		this.payments = payments;
		this.accounts = accounts;
		this.key = key;
		this.book = book;
		this.events = events;
		this.random = new SecureRandom();
	}

	/**
	 * @throws ConflictException {@code PAYMENT_METHOD_UNAVAILABLE} (the method chosen is
	 * not VietQR, or the seller has no payout account), {@code PAYMENT_ALREADY_INITIATED}
	 */
	@Transactional
	public IssuedQr issue(UUID buyerId, UUID transactionId) {
		TransactionSnapshot transaction = trades.forPayingBuyer(transactionId, buyerId);
		methods.livePayment(transactionId).ifPresent(payment -> {
			throw PaymentMethodService.alreadyInitiated(payment);
		});
		PaymentMethodService.requireAvailable(methods.optionsOf(transaction), PaymentMethod.BANK_TRANSFER_QR);
		requireChosen(transaction, PaymentMethod.BANK_TRANSFER_QR);
		PayoutAccount account = accounts.findActiveByUserId(transaction.sellerId()).orElseThrow();
		PaymentCode code = PaymentCode.random(random);
		String payload = VietQrPayload.of(account.getBankBin(), account.number(key.requireCipher()).digits(),
				transaction.price(), code.transferMemo());
		Payment payment = Payment.issueQr(new Payment.QrIssue(transactionId, buyerId, transaction.sellerId(),
				transaction.price(), code, payload, account.getId()), book.now());
		book.changed(payment);
		return new IssuedQr(payment, account);
	}

	/**
	 * UC-PM-04: only the seller confirms; a stranger gets 404.
	 */
	@Transactional
	public Payment confirmReceived(UUID sellerId, UUID paymentId) {
		Payment payment = payments.findLockedById(paymentId)
			.filter(found -> found.isParty(sellerId))
			.orElseThrow(VietQrService::notFound);
		payment.confirmReceivedBy(sellerId, book.now());
		book.changed(payment);
		events.publishEvent(new TransferConfirmed(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
				payment.getPayeeId(), payment.getAmount(), book.now()));
		return payment;
	}

	static void requireChosen(TransactionSnapshot transaction, PaymentMethod method) {
		if (!method.name().equals(transaction.paymentMethod())) {
			throw new ConflictException(ErrorCodes.PAYMENT_METHOD_UNAVAILABLE,
					"Choose " + method.name() + " as the payment method first.",
					Map.of("method", method.name(), "reason", "METHOD_NOT_CHOSEN"));
		}
	}

	static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.PAYMENT_NOT_FOUND, "Payment not found.");
	}

	/**
	 * The QR and what A23 shows beside it: the seller's bank and masked account.
	 */
	public record IssuedQr(Payment payment, PayoutAccount account) {

	}

}
