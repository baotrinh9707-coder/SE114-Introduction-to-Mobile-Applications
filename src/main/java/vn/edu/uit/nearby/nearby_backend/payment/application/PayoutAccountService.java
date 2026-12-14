package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.identity.PasswordConfirmation;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payout;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumber;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumberCipher;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Bank;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Banks;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.HolderName;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutRepository;

/**
 * UC-PM-02 (FR-PM-02, A24): the seller's payout account. Saving needs the account
 * password; the number is stored encrypted and only its last four digits are ever shown;
 * every save starts the {@code payment.payout_lock_hours_after_change} lock (DEC-PM-13).
 * A payout that failed goes back to PENDING once the seller saves an account.
 */
@Service
public class PayoutAccountService {

	private static final Logger log = LoggerFactory.getLogger(PayoutAccountService.class);

	private final PayoutAccountRepository accounts;

	private final PayoutRepository payouts;

	private final Banks banks;

	private final PayoutAccountKey key;

	private final PasswordConfirmation passwords;

	private final PaymentParameters parameters;

	private final PaymentBook book;

	PayoutAccountService(PayoutAccountRepository accounts, PayoutRepository payouts, Banks banks, PayoutAccountKey key,
			PasswordConfirmation passwords, PaymentParameters parameters, PaymentBook book) {
		this.accounts = accounts;
		this.payouts = payouts;
		this.banks = banks;
		this.key = key;
		this.passwords = passwords;
		this.parameters = parameters;
		this.book = book;
	}

	@Transactional(readOnly = true)
	public Optional<PayoutAccountView> current(UUID userId) {
		return accounts.findActiveByUserId(userId).map(PayoutAccountView::of);
	}

	public List<Bank> banks() {
		return banks.all();
	}

	/**
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException
	 * {@code PAYOUT_ACCOUNT_UNAVAILABLE} without {@code PAYMENT_AES_KEY}
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException
	 * {@code CURRENT_PASSWORD_INVALID}, {@code INVALID_BANK},
	 * {@code INVALID_ACCOUNT_NUMBER}, {@code VALIDATION_FAILED} on the holder name
	 */
	@Transactional
	public PayoutAccountView save(SaveAccount command) {
		AccountNumberCipher cipher = key.requireCipher();
		passwords.requireCurrentPassword(command.userId(), command.password());
		Bank bank = banks.require(command.bankBin());
		AccountNumber number = AccountNumber.of(command.accountNumber());
		HolderName holder = HolderName.of(command.accountHolderName());
		Instant now = book.now();
		accounts.findLockedActiveByUserId(command.userId()).ifPresent(previous -> {
			previous.deactivate(now);
			accounts.saveAndFlush(previous);
		});
		PayoutAccount saved = accounts.saveAndFlush(PayoutAccount.open(command.userId(), bank, number, holder, cipher,
				parameters.payoutLockAfterChange(), now));
		requeueFailedPayouts(command.userId(), now);
		log.info("Payout account of user {} saved: {} {}", command.userId(), bank.shortName(), saved.maskedNumber());
		return PayoutAccountView.of(saved);
	}

	/**
	 * R6 (retention table): the deleted user's accounts are deactivated and their numbers
	 * shredded; payments that refer to them stay (10 years).
	 */
	@Transactional
	public int forget(UUID userId) {
		return accounts.shredAllOf(userId);
	}

	private void requeueFailedPayouts(UUID sellerId, Instant now) {
		for (Payout payout : payouts.findBySellerIdAndStatus(sellerId, PayoutStatus.FAILED)) {
			payout.retry(now);
			payouts.saveAndFlush(payout);
		}
	}

	/**
	 * @param password the account password (FR-PM-02 re-authentication)
	 */
	public record SaveAccount(UUID userId, String bankBin, String accountNumber, String accountHolderName,
			String password) {

		@Override
		public String toString() {
			return "SaveAccount[userId=" + userId + ", bankBin=" + bankBin + "]";
		}

	}

	/**
	 * A24: never the number in clear (FR-PM-02).
	 *
	 * @param maskedAccountNumber "•••• 6789"
	 * @param payoutLockedUntil payouts wait until then after a change
	 */
	@Schema(name = "PayoutAccount")
	public record PayoutAccountView(String bankBin, String bankName, String maskedAccountNumber,
			String accountHolderName, @Nullable Instant payoutLockedUntil, Instant updatedAt) {

		static PayoutAccountView of(PayoutAccount account) {
			return new PayoutAccountView(account.getBankBin(), account.getBankName(), account.maskedNumber(),
					account.getAccountHolderName(), account.getPayoutLockedUntil(), account.getCreatedAt());
		}

	}

}
