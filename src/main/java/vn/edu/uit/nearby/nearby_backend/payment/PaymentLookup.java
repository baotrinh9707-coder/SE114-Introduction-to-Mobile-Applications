package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Read access for the modules that show a transaction's payment block (A22) or react to
 * it, such as Chat and Moderation.
 */
public interface PaymentLookup {

	/**
	 * @return the transaction's newest payment, empty for CASH or before any payment
	 */
	Optional<PaymentSummary> latestForTransaction(UUID transactionId);

	/**
	 * @param method BANK_TRANSFER_QR or SAFE_PAYMENT
	 * @param status a state of {@code tab:sm-payment}
	 * @param provider null for VietQR
	 */
	record PaymentSummary(UUID paymentId, UUID transactionId, String method, String status, @Nullable String provider,
			long amount, long fee, long total, Instant createdAt) {

	}

}
