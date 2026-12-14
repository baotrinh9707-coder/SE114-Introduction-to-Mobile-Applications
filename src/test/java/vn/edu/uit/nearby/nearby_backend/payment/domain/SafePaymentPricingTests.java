package vn.edu.uit.nearby.nearby_backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("SafePaymentPricing (FR-PM-04, FR-PM-12)")
class SafePaymentPricingTests {

	private final SafePaymentPricing pricing = new SafePaymentPricing(new BigDecimal("0.02"), 10_000, 50_000_000);

	@Test
	@DisplayName("FR-PM-04 acceptance: price 500 000 -> fee 10 000, order 510 000")
	void acceptanceExample() {
		assertThat(pricing.feeFor(500_000)).isEqualTo(10_000);
		assertThat(pricing.totalFor(500_000)).isEqualTo(510_000);
	}

	@ParameterizedTest(name = "price {0} -> fee {1}")
	@CsvSource({ "12345, 247", "125, 3", "124, 2", "10000, 200", "50000000, 1000000", "99999, 2000" })
	@DisplayName("the fee is rounded half up to whole VND (PD-7)")
	void roundsHalfUp(long price, long fee) {
		assertThat(pricing.feeFor(price)).isEqualTo(fee);
	}

	@ParameterizedTest(name = "price {0} allowed: {1}")
	@CsvSource({ "9999, false", "10000, true", "50000000, true", "50000001, false" })
	@DisplayName("FR-PM-12: only prices from 10 000 to 50 000 000 VND")
	void limits(long price, boolean allowed) {
		assertThat(pricing.allows(price)).isEqualTo(allowed);
	}

	@Test
	@DisplayName("UC-PM-05 E1: outside the limits is 422 SAFE_PAYMENT_LIMIT with minVnd and maxVnd")
	void limitError() {
		assertThatThrownBy(() -> pricing.requireAllowed(9_999)).isInstanceOf(UnprocessableRequestException.class)
			.satisfies(ex -> {
				UnprocessableRequestException error = (UnprocessableRequestException) ex;
				assertThat(error.getCode()).isEqualTo("SAFE_PAYMENT_LIMIT");
				assertThat(error.getProperties()).containsEntry("minVnd", 10_000L).containsEntry("maxVnd", 50_000_000L);
			});
	}

	@Test
	@DisplayName("inside the limits nothing is thrown")
	void insideLimits() {
		pricing.requireAllowed(10_000);
		pricing.requireAllowed(50_000_000);
	}

	@Test
	@DisplayName("nonsense parameters are refused")
	void invalidParameters() {
		assertThatThrownBy(() -> new SafePaymentPricing(new BigDecimal("-0.01"), 1, 2))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SafePaymentPricing(new BigDecimal("0.02"), 10, 5))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
