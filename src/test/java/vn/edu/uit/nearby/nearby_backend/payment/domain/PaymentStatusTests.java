package vn.edu.uit.nearby.nearby_backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.CONFIRMED_BY_SELLER;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.EXPIRED;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.FAILED;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.PENDING;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.QR_ISSUED;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.REFUNDED;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.REFUND_FAILED;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.REFUND_PENDING;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.RELEASED;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.SUCCEEDED_HELD;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus.VOIDED;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("PaymentStatus: tab:sm-payment")
class PaymentStatusTests {

	static Stream<Arguments> allowedEdges() {
		return Stream.of(Arguments.of(QR_ISSUED, CONFIRMED_BY_SELLER), Arguments.of(QR_ISSUED, VOIDED),
				Arguments.of(PENDING, SUCCEEDED_HELD), Arguments.of(PENDING, FAILED), Arguments.of(PENDING, EXPIRED),
				Arguments.of(SUCCEEDED_HELD, RELEASED), Arguments.of(SUCCEEDED_HELD, REFUND_PENDING),
				Arguments.of(REFUND_PENDING, REFUNDED), Arguments.of(REFUND_PENDING, REFUND_FAILED),
				Arguments.of(REFUND_FAILED, REFUND_PENDING));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("allowedEdges")
	void everyEdgeOfTheTableIsAllowed(PaymentStatus from, PaymentStatus to) {
		assertThat(from.canMoveTo(to)).isTrue();
	}

	@Test
	@DisplayName("no other edge exists, and none leaves CONFIRMED_BY_SELLER, VOIDED, FAILED, EXPIRED, RELEASED or "
			+ "REFUNDED")
	void everyOtherEdgeIsRefused() {
		Set<String> allowed = new java.util.HashSet<>();
		allowedEdges().forEach(edge -> allowed.add(edge.get()[0] + ">" + edge.get()[1]));
		for (PaymentStatus from : PaymentStatus.values()) {
			for (PaymentStatus to : PaymentStatus.values()) {
				assertThat(from.canMoveTo(to)).as(from + " -> " + to).isEqualTo(allowed.contains(from + ">" + to));
			}
		}
		for (PaymentStatus terminal : EnumSet.of(CONFIRMED_BY_SELLER, VOIDED, FAILED, EXPIRED, RELEASED, REFUNDED)) {
			assertThat(EnumSet.allOf(PaymentStatus.class)).noneMatch(terminal::canMoveTo);
		}
	}

	@Test
	@DisplayName("live statuses are QR_ISSUED, PENDING and SUCCEEDED_HELD (one per transaction)")
	void liveStatuses() {
		assertThat(PaymentStatus.liveStatuses()).containsExactlyInAnyOrder(QR_ISSUED, PENDING, SUCCEEDED_HELD);
		assertThat(RELEASED.isLive()).isFalse();
	}

	@Test
	@DisplayName("money is held while SUCCEEDED_HELD, REFUND_PENDING or REFUND_FAILED (FR-ID-16)")
	void holdsMoney() {
		assertThat(EnumSet.allOf(PaymentStatus.class).stream().filter(PaymentStatus::holdsMoney))
			.containsExactlyInAnyOrder(SUCCEEDED_HELD, REFUND_PENDING, REFUND_FAILED);
	}

}
