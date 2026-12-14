package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A seller's bank account for payouts and VietQR (FR-PM-02). The number is stored only
 * encrypted with its last four digits; a change deactivates the old row, inserts a new
 * one and locks payouts for {@code payment.payout_lock_hours_after_change}.
 */
@Getter
@Entity
@Table(name = "payout_accounts")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PayoutAccount {

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Column(name = "bank_bin", nullable = false, updatable = false)
	private String bankBin;

	@Column(name = "bank_name", nullable = false, updatable = false)
	private String bankName;

	@Column(name = "account_number_enc", nullable = false, updatable = false)
	private byte[] accountNumberEnc;

	@Column(name = "account_last4", nullable = false, updatable = false)
	@JdbcTypeCode(SqlTypes.CHAR)
	private String accountLast4;

	@Column(name = "account_holder_name", nullable = false, updatable = false)
	private String accountHolderName;

	@Column(nullable = false)
	private boolean active;

	@Column(name = "payout_locked_until")
	private @Nullable Instant payoutLockedUntil;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * @param lockAfterChange how long payouts wait after this change (24 hours);
	 * {@code Duration.ZERO} for no lock
	 */
	public static PayoutAccount open(UUID userId, Bank bank, AccountNumber number, HolderName holder,
			AccountNumberCipher cipher, Duration lockAfterChange, Instant now) {
		PayoutAccount account = new PayoutAccount();
		account.id = UUID.randomUUID();
		account.userId = Objects.requireNonNull(userId, "userId");
		account.bankBin = bank.bin();
		account.bankName = bank.shortName();
		account.accountNumberEnc = cipher.encrypt(number);
		account.accountLast4 = number.last4();
		account.accountHolderName = holder.value();
		account.active = true;
		account.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
		account.updatedAt = account.createdAt;
		account.payoutLockedUntil = lockAfterChange.isZero() ? null : account.createdAt.plus(lockAfterChange);
		return account;
	}

	public void deactivate(Instant now) {
		active = false;
		updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

	public String maskedNumber() {
		return AccountNumber.mask(accountLast4);
	}

	public boolean isUsableForPayout(Instant now) {
		Instant lockEnd = payoutLockedUntil;
		return active && (lockEnd == null || !now.isBefore(lockEnd));
	}

	public AccountNumber number(AccountNumberCipher cipher) {
		return cipher.decrypt(accountNumberEnc);
	}

}
