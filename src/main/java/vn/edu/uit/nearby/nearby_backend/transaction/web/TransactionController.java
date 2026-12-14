package vn.edu.uit.nearby.nearby_backend.transaction.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.idempotency.Idempotent;
import vn.edu.uit.nearby.nearby_backend.transaction.application.AppointmentService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.CompletionService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.DealService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.OfferService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionQueries;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionQueries.AppointmentView;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionQueries.TransactionDetail;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionQueries.TransactionSummary;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionOrigin;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;

/**
 * Offers, reservations, sale marking, confirmations, cancellation and history
 * (FR-TX-01..14, UC-LS-05; screens A18, A20, A21, A22). Every command answers with the
 * transaction as A22 shows it. Someone else's transaction is 404.
 */
@Tag(name = "Transactions",
		description = "Offers, reservations, sale marking, confirmations, cancellation, history (FR-TX; A20-A22)")
@RestController
@RequestMapping(ApiPaths.TRANSACTIONS_BASE)
public class TransactionController {

	static final String IDEMPOTENCY_KEY_DESCRIPTION = "UUID; resending the same key and body returns the stored "
			+ "response";

	private final OfferService offers;

	private final DealService deals;

	private final CompletionService completion;

	private final AppointmentService appointments;

	private final TransactionQueries queries;

	public TransactionController(OfferService offers, DealService deals, CompletionService completion,
			AppointmentService appointments, TransactionQueries queries) {
		this.offers = offers;
		this.deals = deals;
		this.completion = completion;
		this.appointments = appointments;
		this.queries = queries;
	}

	@Operation(operationId = "makeOffer", summary = "Make an offer, or ask for a free item at price 0 (UC-TX-01, A20)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping
	@ApiResponse(responseCode = "201", description = "OFFERED for 48 hours; Location points to it")
	@ApiResponse(responseCode = "403",
			description = "TRADING_GATE_FAILED: reasons | OUT_OF_RANGE | CONTACT_NOT_ALLOWED: blocked")
	@ApiResponse(responseCode = "404", description = "LISTING_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "LISTING_NOT_AVAILABLE: not ACTIVE | LISTING_AREA_EXPIRED | "
					+ "OFFER_ALREADY_OPEN: transactionId of the open one")
	@ApiResponse(responseCode = "422", description = "SELF_ACTION_NOT_ALLOWED: own listing | INVALID_OFFER_PRICE: "
			+ "not the list price when offers are off, not 0 for a free item; listPrice")
	public ResponseEntity<TransactionDetail> offer(@Valid @RequestBody TradeRequests.CreateOffer request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		Transaction offer = offers.offer(me, request.listingId(), request.price(), request.note(), idempotencyKey);
		return created(me, offer);
	}

	@Operation(operationId = "listTransactions",
			summary = "My purchases and sales, newest first (UC-TX-11, FR-TX-14, A21)")
	@GetMapping
	public CursorPage<TransactionSummary> list(
			@Parameter(description = "BUYER or SELLER; both sides when omitted") @RequestParam(
					required = false) @Nullable TradeRole role,
			@Parameter(description = "Statuses to show, all when omitted") @RequestParam(
					required = false) @Nullable List<TransactionStatus> status,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return queries.list(CurrentUser.requireId(), role, status == null ? List.of() : status, cursor, limit);
	}

	@Operation(operationId = "getTransaction",
			summary = "One transaction with its timeline, meetings and the caller's actions (A22)")
	@GetMapping("/{transactionId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND: unknown or not the caller's")
	public TransactionDetail detail(@PathVariable UUID transactionId) {
		return queries.detail(CurrentUser.requireId(), transactionId);
	}

	@Operation(operationId = "acceptOffer",
			summary = "Accept an offer: listing RESERVED, other offers REJECTED (UC-TX-03, FR-TX-06)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/accept")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the seller")
	@ApiResponse(responseCode = "409", description = "TRANSACTION_NOT_OFFERED | LISTING_ALREADY_RESERVED: another "
			+ "transaction holds the listing | LISTING_NOT_AVAILABLE | LISTING_AREA_EXPIRED | VERSION_CONFLICT")
	public TransactionDetail accept(@PathVariable UUID transactionId,
			@Valid @RequestBody TradeRequests.VersionOnly request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		offers.accept(me, transactionId, request.version(), idempotencyKey);
		return queries.detail(me, transactionId);
	}

	@Operation(operationId = "rejectOffer", summary = "Reject an offer (UC-TX-03)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/reject")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the seller")
	@ApiResponse(responseCode = "409", description = "TRANSACTION_NOT_OFFERED | VERSION_CONFLICT")
	public TransactionDetail reject(@PathVariable UUID transactionId, @Valid @RequestBody TradeRequests.Reject request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		offers.reject(me, transactionId, request.version(), request.reason(), idempotencyKey);
		return queries.detail(me, transactionId);
	}

	@Operation(operationId = "withdrawOffer", summary = "Withdraw my offer (UC-TX-04)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/withdraw")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the buyer")
	@ApiResponse(responseCode = "409",
			description = "TRANSACTION_ALREADY_ACCEPTED: cancel instead | TRANSACTION_NOT_OFFERED | VERSION_CONFLICT")
	public TransactionDetail withdraw(@PathVariable UUID transactionId,
			@Valid @RequestBody TradeRequests.VersionOnly request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		offers.withdraw(me, transactionId, request.version(), idempotencyKey);
		return queries.detail(me, transactionId);
	}

	@Operation(operationId = "reserveForChatPartner",
			summary = "Reserve the listing for a chat partner (UC-TX-05, A18)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/reservations")
	@ApiResponse(responseCode = "201", description = "ACCEPTED; listing RESERVED; open offers REJECTED")
	@ApiResponse(responseCode = "403", description = "TRADING_GATE_FAILED | OUT_OF_RANGE | CONTACT_NOT_ALLOWED")
	@ApiResponse(responseCode = "404", description = "LISTING_NOT_FOUND: unknown or not the caller's")
	@ApiResponse(responseCode = "409",
			description = "LISTING_ALREADY_RESERVED | INVALID_LISTING_STATE: not ACTIVE "
					+ "| COUNTERPART_UNAVAILABLE: the buyer's account is locked")
	@ApiResponse(responseCode = "422", description = "NOT_A_CHAT_PARTNER | INVALID_OFFER_PRICE")
	public ResponseEntity<TransactionDetail> reserve(@Valid @RequestBody TradeRequests.Reserve request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		return created(me, deals.reserve(me, request.listingId(), request.buyerId(), request.price(), idempotencyKey));
	}

	@Operation(operationId = "markSoldToChatPartner",
			summary = "Mark the listing sold to a chat partner or to the buyer of its ACCEPTED transaction "
					+ "(UC-LS-05, FR-LS-09 a)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/mark-sold")
	@ApiResponse(responseCode = "200", description = "Branch A: the ACCEPTED transaction now carries the sale")
	@ApiResponse(responseCode = "201",
			description = "Branch B: a new ACCEPTED transaction; listing SOLD; the buyer " + "may deny within 72 hours")
	@ApiResponse(responseCode = "403", description = "TRADING_GATE_FAILED | CONTACT_NOT_ALLOWED")
	@ApiResponse(responseCode = "404", description = "LISTING_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "LISTING_ALREADY_RESERVED: another buyer holds it | "
					+ "INVALID_LISTING_STATE | COUNTERPART_UNAVAILABLE")
	@ApiResponse(responseCode = "422", description = "NOT_A_CHAT_PARTNER | INVALID_OFFER_PRICE")
	public ResponseEntity<TransactionDetail> markSold(@Valid @RequestBody TradeRequests.MarkSold request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		Transaction sale = deals.markSold(me, request.listingId(), request.buyerId(), request.price(), idempotencyKey);
		if (sale.getOrigin() == TransactionOrigin.MARK_SOLD) {
			return created(me, sale);
		}
		return ResponseEntity.ok(queries.detail(me, sale.getId()));
	}

	@Operation(operationId = "denySale", summary = "Deny a sale marked to me, within 72 hours (UC-TX-08 A6)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/deny-sale")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the buyer")
	@ApiResponse(responseCode = "409",
			description = "SALE_DENY_WINDOW_CLOSED | TRANSACTION_NOT_ACCEPTED | " + "DISPUTE_OPEN | VERSION_CONFLICT")
	public TransactionDetail denySale(@PathVariable UUID transactionId,
			@Valid @RequestBody TradeRequests.VersionOnly request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		deals.denySale(me, transactionId, request.version(), idempotencyKey);
		return queries.detail(me, transactionId);
	}

	@Operation(operationId = "confirmHandover", summary = "Seller: I handed the item over (UC-TX-07, FR-TX-08)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/confirm-handover")
	@ApiResponse(responseCode = "200",
			description = "Recorded; COMPLETED when the buyer had confirmed; repeating it changes nothing")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the seller")
	@ApiResponse(responseCode = "409", description = "TRANSACTION_NOT_ACCEPTED | DISPUTE_OPEN | VERSION_CONFLICT")
	public TransactionDetail confirmHandover(@PathVariable UUID transactionId,
			@Valid @RequestBody TradeRequests.VersionOnly request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		return confirm(TradeRole.SELLER, transactionId, request, idempotencyKey);
	}

	@Operation(operationId = "confirmReceipt", summary = "Buyer: I received the item (UC-TX-08, FR-TX-08)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/confirm-receipt")
	@ApiResponse(responseCode = "200",
			description = "Recorded; COMPLETED when the seller had confirmed; repeating it changes nothing")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the buyer")
	@ApiResponse(responseCode = "409", description = "TRANSACTION_NOT_ACCEPTED | DISPUTE_OPEN | VERSION_CONFLICT")
	public TransactionDetail confirmReceipt(@PathVariable UUID transactionId,
			@Valid @RequestBody TradeRequests.VersionOnly request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		return confirm(TradeRole.BUYER, transactionId, request, idempotencyKey);
	}

	@Operation(operationId = "cancelTransaction",
			summary = "Cancel an ACCEPTED transaction before any confirmation (UC-TX-09, FR-TX-10)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/cancel")
	@ApiResponse(responseCode = "200",
			description = "CANCELLED; listing ACTIVE; lateCancellation when within 2 hours " + "of a confirmed meeting")
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: reasonCode missing or BUYER_DENIED")
	@ApiResponse(responseCode = "409", description = "TRANSACTION_NOT_ACCEPTED | CONFIRMATION_RECORDED: report a "
			+ "problem instead | DISPUTE_OPEN | VERSION_CONFLICT")
	public TransactionDetail cancel(@PathVariable UUID transactionId, @Valid @RequestBody TradeRequests.Cancel request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		completion.cancel(me, transactionId, request.version(), request.reasonCode(), request.note(), idempotencyKey);
		return queries.detail(me, transactionId);
	}

	@Operation(operationId = "proposeAppointment",
			summary = "Propose a meeting or replace a PROPOSED or CONFIRMED one (UC-TX-06, FR-TX-07, A19)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{transactionId}/appointments")
	@ApiResponse(responseCode = "201", description = "PROPOSED; the other party confirms or declines")
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: meetAt not in the future, placeName")
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "TRANSACTION_NOT_ACCEPTED")
	public ResponseEntity<AppointmentView> propose(@PathVariable UUID transactionId,
			@Valid @RequestBody TradeRequests.Meeting request) {
		AppointmentView proposal = AppointmentView
			.of(appointments.propose(CurrentUser.requireId(), transactionId, request.toPlan()));
		return ResponseEntity.status(HttpStatus.CREATED).body(proposal);
	}

	private TransactionDetail confirm(TradeRole side, UUID transactionId, TradeRequests.VersionOnly request,
			UUID idempotencyKey) {
		UUID me = CurrentUser.requireId();
		completion.confirm(me, side, transactionId, request.version(), idempotencyKey);
		return queries.detail(me, transactionId);
	}

	private ResponseEntity<TransactionDetail> created(UUID me, Transaction transaction) {
		return ResponseEntity.created(URI.create(ApiPaths.TRANSACTIONS_BASE + "/" + transaction.getId()))
			.body(queries.detail(me, transaction.getId()));
	}

}
