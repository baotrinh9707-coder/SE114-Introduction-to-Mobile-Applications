package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummary;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentListRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.RefundRepository;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * UC-PM-06 (FR-PM-10, A25): the caller's payments as buyer or seller, newest first, and
 * one receipt with amount, fee, total, method, provider, status, times, counterpart,
 * refund and payout. The amounts are those of the ledger journals. A stranger gets 404
 * (FR-ID-18); the buyer sees the seller's bank and masked account, never the number
 * (PD-13).
 */
@Service
@Transactional(readOnly = true)
public class PaymentQueries {

	private final PaymentRepository payments;

	private final RefundRepository refunds;

	private final PayoutRepository payouts;

	private final PayoutAccountRepository accounts;

	private final PaymentListRepository lists;

	private final UserSummaries users;

	PaymentQueries(PaymentRepository payments, RefundRepository refunds, PayoutRepository payouts,
			PayoutAccountRepository accounts, PaymentListRepository lists, UserSummaries users) {
		this.payments = payments;
		this.refunds = refunds;
		this.payouts = payouts;
		this.accounts = accounts;
		this.lists = lists;
		this.users = users;
	}

	/**
	 * @param role PAYER for what the user paid, PAYEE for what the user received, null
	 * for both
	 */
	public CursorPage<PaymentHistoryItem> history(UUID userId, @Nullable PaymentRole role, @Nullable String cursor,
			@Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Boolean asPayer = role == null ? null : role == PaymentRole.PAYER;
		List<UUID> ids = lists.pageOfUser(userId, asPayer, Cursor.decode(cursor).orElse(null), limit + 1);
		Map<UUID, Payment> byId = payments.findAllById(ids)
			.stream()
			.collect(Collectors.toMap(Payment::getId, Function.identity()));
		List<Payment> page = ids.stream().map(byId::get).toList();
		Map<UUID, UserSummary> names = users
			.summariesOf(page.stream().map(p -> counterpartOf(p, userId)).collect(Collectors.toSet()));
		return CursorPage.of(page, limit, p -> new Cursor(p.getCreatedAt(), p.getId()))
			.map(p -> PaymentHistoryItem.of(p, userId, names.get(counterpartOf(p, userId))));
	}

	public PaymentDetail detail(UUID userId, UUID paymentId) {
		Payment payment = payments.findById(paymentId)
			.filter(found -> found.isParty(userId))
			.orElseThrow(VietQrService::notFound);
		UUID counterpart = counterpartOf(payment, userId);
		UserSummary summary = users.summariesOf(Set.of(counterpart)).get(counterpart);
		PayoutAccount sellerAccount = payment.getPayoutAccountId() == null ? null
				: accounts.findById(payment.getPayoutAccountId()).orElse(null);
		return new PaymentDetail(PaymentHistoryItem.of(payment, userId, summary), payment.getGatewayOrderId(),
				payment.getTransferMemo(), payment.getQrPayload(),
				payment.getStatus() == PaymentStatus.PENDING ? payment.getPaymentUrl() : null, payment.getExpiresAt(),
				payment.getSucceededAt(), payment.getConfirmedAt(), payment.getReleasedAt(), payment.getRefundedAt(),
				payment.getFailureCode(), sellerAccount == null ? null : sellerAccount.getBankName(),
				sellerAccount == null ? null : sellerAccount.maskedNumber(),
				refunds.findByPaymentId(paymentId)
					.map(r -> new RefundInfo(r.getId(), r.getAmount(), r.getReason().name(), r.getStatus().name(),
							r.getCompletedAt()))
					.orElse(null),
				payment.getPayeeId().equals(userId) ? payouts.findByPaymentId(paymentId)
					.map(p -> new PayoutInfo(p.getId(), p.getAmount(), p.getStatus(), p.getScheduledAt(),
							p.getPaidAt()))
					.orElse(null) : null);
	}

	private static UUID counterpartOf(Payment payment, UUID userId) {
		return payment.getPayerId().equals(userId) ? payment.getPayeeId() : payment.getPayerId();
	}

	public enum PaymentRole {

		PAYER, PAYEE

	}

	/**
	 * One row of A25.
	 *
	 * @param role PAYER when the caller paid, PAYEE when the caller received
	 * @param provider null for VietQR
	 */
	@Schema(name = "PaymentHistoryItem")
	public record PaymentHistoryItem(UUID paymentId, UUID transactionId, PaymentRole role, PaymentMethod method,
			PaymentStatus status, @Nullable String provider, long amount, long fee, long total, UUID counterpartId,
			String counterpartName, Instant createdAt) {

		static PaymentHistoryItem of(Payment p, UUID userId, @Nullable UserSummary counterpart) {
			boolean payer = p.getPayerId().equals(userId);
			return new PaymentHistoryItem(p.getId(), p.getTransactionId(),
					payer ? PaymentRole.PAYER : PaymentRole.PAYEE, p.getMethod(), p.getStatus(), p.getProvider(),
					p.getAmount(), p.getFee(), p.totalAmount(), payer ? p.getPayeeId() : p.getPayerId(),
					counterpart == null ? "Người dùng" : counterpart.displayName(), p.getCreatedAt());
		}

	}

	/**
	 * A receipt (FR-PM-10).
	 *
	 * @param paymentUrl the provider's page while PENDING, otherwise null
	 * @param qrPayload the EMVCo string of a VietQR, to render as a QR code
	 * @param sellerBankName the seller's bank of a VietQR
	 * @param sellerMaskedAccount "•••• 6789", never the number
	 * @param payout only the seller sees it
	 */
	@Schema(name = "PaymentDetail")
	public record PaymentDetail(PaymentHistoryItem summary, @Nullable String paymentCode, @Nullable String transferMemo,
			@Nullable String qrPayload, @Nullable String paymentUrl, @Nullable Instant expiresAt,
			@Nullable Instant succeededAt, @Nullable Instant confirmedAt, @Nullable Instant releasedAt,
			@Nullable Instant refundedAt, @Nullable String failureCode, @Nullable String sellerBankName,
			@Nullable String sellerMaskedAccount, @Nullable RefundInfo refund, @Nullable PayoutInfo payout) {

	}

	@Schema(name = "PaymentRefundInfo")
	public record RefundInfo(UUID refundId, long amount, String reason, String status, @Nullable Instant completedAt) {

	}

	@Schema(name = "PaymentPayoutInfo")
	public record PayoutInfo(UUID payoutId, long amount, PayoutStatus status, Instant scheduledAt,
			@Nullable Instant paidAt) {

	}

}
