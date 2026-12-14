package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackEvent;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.Rejected;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.Verified;

/**
 * The contract every provider adapter keeps (plan "One port, many providers", NFR-32): a
 * correctly signed callback is read, a forged or modified one is rejected, a replay is
 * recognisable by the same event id, and every outcome has an answer in the provider's
 * format. Each adapter extends this class with its own signed examples.
 */
abstract class PaymentGatewayContractTests {

	static final String ORDER = "ABCDEFGH23";

	static final long TOTAL = 510_000;

	abstract PaymentGateway gateway();

	abstract CallbackRequest signed(String orderId, long amountVnd, String transactionNo, boolean paid);

	abstract CallbackRequest withAmountChangedAfterSigning(CallbackRequest signed, long amountVnd);

	abstract CallbackRequest withForeignSignature(CallbackRequest signed);

	@Test
	@DisplayName("a correctly signed success is read: order, amount in VND, provider transaction")
	void readsASignedSuccess() {
		CallbackEvent event = verified(gateway().parseCallback(signed(ORDER, TOTAL, "T-1", true)));

		assertThat(event.kind()).isEqualTo(CallbackEvent.Kind.PAYMENT_SUCCESS);
		assertThat(event.orderId()).isEqualTo(ORDER);
		assertThat(event.amountVnd()).isEqualTo(TOTAL);
		assertThat(event.gatewayTxnId()).isEqualTo("T-1");
	}

	@Test
	@DisplayName("a signed failure is a PAYMENT_FAILED event with the provider's code")
	void readsASignedFailure() {
		CallbackEvent event = verified(gateway().parseCallback(signed(ORDER, TOTAL, "T-2", false)));

		assertThat(event.kind()).isEqualTo(CallbackEvent.Kind.PAYMENT_FAILED);
		assertThat(event.failureCode()).isNotBlank();
	}

	@Test
	@DisplayName("NFR-32: a callback modified after signing is rejected")
	void rejectsAModifiedCallback() {
		CallbackRequest modified = withAmountChangedAfterSigning(signed(ORDER, TOTAL, "T-3", true), 1);

		assertThat(gateway().parseCallback(modified)).isInstanceOf(Rejected.class);
	}

	@Test
	@DisplayName("NFR-32: a callback signed with another secret is rejected")
	void rejectsAForgedCallback() {
		assertThat(gateway().parseCallback(withForeignSignature(signed(ORDER, TOTAL, "T-4", true))))
			.isInstanceOf(Rejected.class);
	}

	@Test
	@DisplayName("a replay carries the same event id, which the service uses to answer DUPLICATE")
	void replayHasTheSameEventId() {
		CallbackRequest request = signed(ORDER, TOTAL, "T-5", true);

		assertThat(verified(gateway().parseCallback(request)).eventId())
			.isEqualTo(verified(gateway().parseCallback(request)).eventId());
	}

	@Test
	@DisplayName("every outcome has an answer in the provider's format")
	void answersEveryOutcome() {
		for (CallbackOutcome outcome : CallbackOutcome.values()) {
			assertThat(gateway().reply(outcome).body()).isNotBlank();
		}
	}

	static CallbackEvent verified(PaymentGateway.CallbackVerdict verdict) {
		assertThat(verdict).isInstanceOf(Verified.class);
		return ((Verified) verdict).event();
	}

}
