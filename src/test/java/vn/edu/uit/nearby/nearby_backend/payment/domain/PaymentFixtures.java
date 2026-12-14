package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Test data for the payment domain: a 500 000 VND item, fee 10 000 (SRS appendix D).
 */
public final class PaymentFixtures {

	public static final Instant NOW = Instant.parse("2026-12-01T03:00:00Z");

	public static final long PRICE = 500_000;

	public static final long FEE = 10_000;

	public static final Duration LINK_TTL = Duration.ofMinutes(15);

	public static final PaymentCode CODE = new PaymentCode("ABCDEFGH23");

	private PaymentFixtures() {
	}

	public static Payment pendingSafe() {
		return Payment.startSafe(new Payment.SafeStart(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), PRICE,
				FEE, "SANDBOX", CODE, LINK_TTL), NOW);
	}

	public static Payment heldSafe() {
		Payment payment = pendingSafe();
		payment.succeed("GW-1", NOW.plusSeconds(60));
		return payment;
	}

	public static Payment issuedQr() {
		return Payment.issueQr(new Payment.QrIssue(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), PRICE, CODE,
				"000201", UUID.randomUUID()), NOW);
	}

}
