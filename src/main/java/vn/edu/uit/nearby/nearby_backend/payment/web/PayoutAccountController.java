package vn.edu.uit.nearby.nearby_backend.payment.web;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.payment.application.PayoutAccountService;
import vn.edu.uit.nearby.nearby_backend.payment.application.PayoutAccountService.PayoutAccountView;
import vn.edu.uit.nearby.nearby_backend.payment.application.PayoutAccountService.SaveAccount;
import vn.edu.uit.nearby.nearby_backend.payment.web.PaymentRequests.BankResponse;
import vn.edu.uit.nearby.nearby_backend.payment.web.PaymentRequests.SavePayoutAccountRequest;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;

/**
 * The seller's payout account and the NAPAS bank list (FR-PM-02, UC-PM-02, A24). The
 * account number is never returned in clear.
 */
@Tag(name = "Payout account", description = "The seller's bank account for VietQR and payouts (FR-PM-02; A24)")
@RestController
public class PayoutAccountController {

	private final PayoutAccountService accounts;

	public PayoutAccountController(PayoutAccountService accounts) {
		this.accounts = accounts;
	}

	@Operation(operationId = "getPayoutAccount", summary = "My current payout account, masked (A24)")
	@GetMapping(ApiPaths.PAYOUT_ACCOUNT)
	@ApiResponse(responseCode = "200", description = "The account")
	@ApiResponse(responseCode = "204", description = "No payout account yet")
	public ResponseEntity<PayoutAccountView> current() {
		return accounts.current(CurrentUser.requireId())
			.map(ResponseEntity::ok)
			.orElseGet(() -> ResponseEntity.noContent().build());
	}

	@Operation(operationId = "savePayoutAccount",
			summary = "Save or change my payout account; needs the password; payouts wait 24 h after a change "
					+ "(UC-PM-02)")
	@PutMapping(ApiPaths.PAYOUT_ACCOUNT)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "CURRENT_PASSWORD_INVALID | INVALID_BANK: bankBin | "
					+ "INVALID_ACCOUNT_NUMBER | VALIDATION_FAILED: accountHolderName")
	@ApiResponse(responseCode = "503", description = "PAYOUT_ACCOUNT_UNAVAILABLE: server without its account key")
	public PayoutAccountView save(@Valid @RequestBody SavePayoutAccountRequest request) {
		return accounts.save(new SaveAccount(CurrentUser.requireId(), request.bankBin(), request.accountNumber(),
				request.accountHolderName(), request.password()));
	}

	@Operation(operationId = "listBanks", summary = "NAPAS banks for the A24 picker")
	@GetMapping(ApiPaths.BANKS)
	public List<BankResponse> banks() {
		return accounts.banks().stream().map(BankResponse::of).toList();
	}

}
