package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations;
import vn.edu.uit.nearby.nearby_backend.payment.PayoutFailed;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payout;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Refund;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentListRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutBatchTotals;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.RefundRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * Finance operations of W08 (FR-AD-09, plan PD-10) for the FINANCE permission (register
 * PM-W2, closed by the Admin Console): payments, failed refunds and their retry, manual
 * payout batches and marking them paid (FR-PM-07). Each command writes one
 * {@code audit_log} row through {@link AdminAudit} in its own transaction (FR-AD-03);
 * account numbers stay masked everywhere, the batch file included (FR-PM-02).
 */
@Service
public class FinanceService implements FinanceOperations {

	private static final Logger log = LoggerFactory.getLogger(FinanceService.class);

	private static final DateTimeFormatter BATCH_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

	private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

	private static final String STATUS = "status";

	private static final String PAYOUT_BATCH = "PAYOUT_BATCH";

	private final PaymentRepository payments;

	private final RefundRepository refunds;

	private final PayoutRepository payouts;

	private final PayoutAccountRepository accounts;

	private final PaymentListRepository lists;

	private final RefundService refundService;

	private final PaymentBook book;

	private final ApplicationEventPublisher events;

	private final AdminAudit audit;

	private final UserSummaries users;

	FinanceService(PaymentRepository payments, RefundRepository refunds, PayoutRepository payouts,
			PayoutAccountRepository accounts, PaymentListRepository lists, RefundService refundService,
			PaymentBook book, ApplicationEventPublisher events, AdminAudit audit, UserSummaries users) {
		this.payments = payments;
		this.refunds = refunds;
		this.payouts = payouts;
		this.accounts = accounts;
		this.lists = lists;
		this.refundService = refundService;
		this.book = book;
		this.events = events;
		this.audit = audit;
		this.users = users;
	}

	@Override
	@Transactional(readOnly = true)
	public CursorPage<FinancePayment> payments(@Nullable String status, @Nullable String cursor,
			@Nullable Integer requestedLimit) {
		String filter = status == null ? null : parse(status, PaymentStatus.class).name();
		int limit = CursorPage.clampLimit(requestedLimit);
		List<UUID> ids = lists.pageOfAll("payments", filter, Cursor.decode(cursor).orElse(null), limit + 1);
		Map<UUID, Payment> byId = payments.findAllById(ids)
			.stream()
			.collect(Collectors.toMap(Payment::getId, Function.identity()));
		List<Payment> page = ids.stream().map(byId::get).toList();
		Map<UUID, String> names = users
			.displayNamesOf(page.stream().flatMap(p -> Stream.of(p.getPayerId(), p.getPayeeId())).toList());
		return CursorPage.of(page, limit, p -> new Cursor(p.getCreatedAt(), p.getId()))
			.map(p -> financePayment(p, names));
	}

	@Override
	@Transactional(readOnly = true)
	public CursorPage<FinanceRefund> refunds(@Nullable String status, @Nullable String cursor,
			@Nullable Integer requestedLimit) {
		String filter = status == null ? null : parse(status, PaymentStatus.class).name();
		int limit = CursorPage.clampLimit(requestedLimit);
		List<UUID> ids = lists.pageOfAll("refunds", filter, Cursor.decode(cursor).orElse(null), limit + 1);
		Map<UUID, Refund> byId = refunds.findAllById(ids)
			.stream()
			.collect(Collectors.toMap(Refund::getId, Function.identity()));
		List<Refund> page = ids.stream().map(byId::get).toList();
		return CursorPage.of(page, limit, r -> new Cursor(r.getCreatedAt(), r.getId())).map(refundsWithBuyers(page));
	}

	@Override
	@Transactional
	public FinanceRefund retryRefund(UUID refundId, UUID financeUserId) {
		Refund refund = refundService.retryByFinance(refundId);
		audit.record(AuditRecord.of(financeUserId, "REFUND_RETRIED", "REFUND", refundId)
			.withBefore(Map.of(STATUS, PaymentStatus.REFUND_FAILED.name()))
			.withAfter(Map.of(STATUS, refund.getStatus().name())));
		log.info("Finance {} retried refund {}", financeUserId, refundId);
		return refundsWithBuyers(List.of(refund)).apply(refund);
	}

	@Override
	@Transactional(readOnly = true)
	public CursorPage<PayoutBatchSummary> payoutBatches(@Nullable String cursor, @Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		PageRequest page = PageRequest.ofSize(limit + 1);
		List<PayoutBatchTotals> fetched = PayoutBatchCursor.decode(cursor)
			.map(after -> payouts.findBatchTotalsAfter(after.batchedAt(), after.batchRef(), page))
			.orElseGet(() -> payouts.findBatchTotals(page));
		boolean hasMore = fetched.size() > limit;
		List<PayoutBatchTotals> shown = hasMore ? fetched.subList(0, limit) : fetched;
		String next = hasMore ? new PayoutBatchCursor(shown.getLast().batchedAt(), shown.getLast().batchRef()).encode()
				: null;
		return new CursorPage<>(shown.stream().map(FinanceService::batchSummary).toList(), next, hasMore);
	}

	@Override
	@Transactional
	public PayoutBatch createPayoutBatch(UUID financeUserId) {
		Instant now = book.now();
		List<Payout> due = payouts.findLockedDuePending(now);
		Map<UUID, PayoutAccount> accountsBySeller = accounts
			.activeByUser(due.stream().map(Payout::getSellerId).distinct().toList());
		String batchRef = "PB-" + BATCH_TIME.format(LocalDateTime.ofInstant(now, VIETNAM)) + "-"
				+ UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
		List<Payout> batched = new ArrayList<>();
		for (Payout payout : due) {
			PayoutAccount account = accountsBySeller.get(payout.getSellerId());
			if (payout.isReadyForBatch(account, now)) {
				payout.addToBatch(batchRef, account, now);
				batched.add(payouts.saveAndFlush(payout));
			}
		}
		PayoutBatch created = batchOf(batchRef, batched);
		audit.record(AuditRecord.of(financeUserId, "PAYOUT_BATCH_CREATED", PAYOUT_BATCH, batchRef)
			.withAfter(Map.of("payoutCount", created.payoutCount(), "totalAmount", created.totalAmount())));
		log.info("Finance {} created payout batch {} with {} payouts", financeUserId, batchRef, batched.size());
		return created;
	}

	@Override
	@Transactional(readOnly = true)
	public PayoutBatch payoutBatch(String batchRef) {
		List<Payout> batch = payouts.findByBatchRefOrderById(batchRef);
		if (batch.isEmpty()) {
			throw batchNotFound();
		}
		return batchOf(batchRef, batch);
	}

	@Override
	@Transactional
	public PayoutBatch markPayoutBatchPaid(String batchRef, UUID financeUserId) {
		List<Payout> batch = payouts.findLockedByBatchRef(batchRef);
		if (batch.isEmpty()) {
			throw batchNotFound();
		}
		Instant now = book.now();
		int paid = 0;
		for (Payout payout : batch) {
			if (payout.getStatus() == PayoutStatus.PROCESSING) {
				paid++;
				payout.markPaid(financeUserId, now);
				payouts.saveAndFlush(payout);
				book.payoutPaid(payments.findById(payout.getPaymentId()).orElseThrow(), payout);
			}
		}
		audit.record(AuditRecord.of(financeUserId, "PAYOUT_MARKED_PAID", PAYOUT_BATCH, batchRef)
			.withAfter(Map.of("paidCount", paid)));
		log.info("Finance {} marked payout batch {} paid", financeUserId, batchRef);
		return batchOf(batchRef, batch);
	}

	@Override
	@Transactional
	public void markPayoutFailed(UUID payoutId, String reason, UUID financeUserId) {
		Payout payout = payouts.findLockedById(payoutId)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.PAYOUT_BATCH_NOT_FOUND, "Payout not found."));
		payout.markFailed(reason, book.now());
		payouts.saveAndFlush(payout);
		events.publishEvent(new PayoutFailed(payout.getId(), payout.getPaymentId(),
				payments.findById(payout.getPaymentId()).map(Payment::getTransactionId).orElseThrow(),
				payout.getSellerId(), payout.getAmount(), reason, book.now()));
		audit.record(AuditRecord.of(financeUserId, "PAYOUT_MARKED_FAILED", "PAYOUT", payoutId)
			.withBefore(Map.of(STATUS, PayoutStatus.PROCESSING.name()))
			.withAfter(Map.of(STATUS, payout.getStatus().name()))
			.withReason(reason));
		log.info("Finance {} marked payout {} failed", financeUserId, payoutId);
	}

	/**
	 * The CSV of a batch (W08): one line per payout with the masked account only.
	 */
	@Transactional(readOnly = true)
	public String payoutBatchCsv(String batchRef) {
		StringBuilder csv = new StringBuilder("payout_id,seller_id,bank_bin,bank_name,account_holder_name,"
				+ "account_number_masked,amount_vnd,status\n");
		for (PayoutLine line : payoutBatch(batchRef).lines()) {
			csv.append(String.join(",", line.payoutId().toString(), line.sellerId().toString(), line.bankBin(),
					csvText(line.bankName()), csvText(line.accountHolderName()), csvText(line.maskedAccountNumber()),
					Long.toString(line.amount()), line.status()))
				.append('\n');
		}
		return csv.toString();
	}

	private PayoutBatch batchOf(String batchRef, List<Payout> batch) {
		Map<UUID, PayoutAccount> byId = accounts
			.findAllById(batch.stream().map(Payout::getPayoutAccountId).filter(id -> id != null).distinct().toList())
			.stream()
			.collect(Collectors.toMap(PayoutAccount::getId, Function.identity()));
		List<PayoutLine> lines = batch.stream().map(payout -> {
			PayoutAccount account = byId.get(payout.getPayoutAccountId());
			return new PayoutLine(payout.getId(), payout.getSellerId(), account == null ? "" : account.getBankName(),
					account == null ? "" : account.getBankBin(), account == null ? "" : account.getAccountHolderName(),
					account == null ? "" : account.maskedNumber(), payout.getAmount(), payout.getStatus().name());
		}).toList();
		return new PayoutBatch(batchRef, lines.size(), lines.stream().mapToLong(PayoutLine::amount).sum(), lines);
	}

	private static FinancePayment financePayment(Payment p, Map<UUID, String> names) {
		return new FinancePayment(p.getId(), p.getTransactionId(), p.getPayerId(), names.get(p.getPayerId()),
				p.getPayeeId(), names.get(p.getPayeeId()), p.getMethod().name(), p.getStatus().name(), p.getProvider(),
				p.getAmount(), p.getFee(), p.totalAmount(), p.getGatewayOrderId(), p.getGatewayTxnId(),
				p.getCreatedAt());
	}

	/**
	 * BG-1: the refund goes back to the payer of its payment; payers and names of a page
	 * are read in one query each.
	 */
	private Function<Refund, FinanceRefund> refundsWithBuyers(List<Refund> page) {
		Map<UUID, UUID> payerByPayment = payments.findAllById(page.stream().map(Refund::getPaymentId).toList())
			.stream()
			.collect(Collectors.toMap(Payment::getId, Payment::getPayerId));
		Map<UUID, String> names = users.displayNamesOf(payerByPayment.values());
		return r -> {
			UUID buyerId = payerByPayment.get(r.getPaymentId());
			return new FinanceRefund(r.getId(), r.getPaymentId(), r.getTransactionId(), buyerId,
					buyerId == null ? null : names.get(buyerId), r.getAmount(), r.getReason().name(),
					r.getStatus().name(), r.getAttemptCount(), r.getNextRetryAt(), r.getLastError(), r.getRequestedBy(),
					r.getCreatedAt());
		};
	}

	private static PayoutBatchSummary batchSummary(PayoutBatchTotals totals) {
		return new PayoutBatchSummary(totals.batchRef(), totals.batchedAt(), totals.payoutCount().intValue(),
				totals.totalAmount(), totals.processingCount().intValue(), totals.paidCount().intValue(),
				totals.failedCount().intValue());
	}

	private static String csvText(String value) {
		return "\"" + value.replace("\"", "\"\"") + "\"";
	}

	private static ResourceNotFoundException batchNotFound() {
		return new ResourceNotFoundException(ErrorCodes.PAYOUT_BATCH_NOT_FOUND, "Payout batch not found.");
	}

	private static <E extends Enum<E>> E parse(String value, Class<E> type) {
		try {
			return Enum.valueOf(type, value);
		}
		catch (IllegalArgumentException ex) {
			throw InvalidRequestException.invalidField("status", "Unknown status " + value + ".");
		}
	}

}
