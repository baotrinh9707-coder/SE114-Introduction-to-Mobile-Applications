package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionTests.assertCode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

class OfferTermsTests {

	@Test
	@DisplayName("BR-09: a free item is requested at 0 only")
	void freeItem() {
		assertThat(OfferTerms.of(0, null, 0, true).price()).isZero();
		assertCode(() -> OfferTerms.of(1_000, null, 0, true), UnprocessableRequestException.class,
				"INVALID_OFFER_PRICE");
	}

	@Test
	@DisplayName("FR-TX-01: without accept_offers the price equals the list price")
	void fixedPrice() {
		assertThat(OfferTerms.of(500_000, null, 500_000, false).price()).isEqualTo(500_000);
		assertCode(() -> OfferTerms.of(450_000, null, 500_000, false), UnprocessableRequestException.class,
				"INVALID_OFFER_PRICE");
	}

	@Test
	@DisplayName("with accept_offers any positive price; 0 and negative are refused")
	void negotiable() {
		assertThat(OfferTerms.of(1, null, 500_000, true).price()).isEqualTo(1);
		assertCode(() -> OfferTerms.of(0, null, 500_000, true), UnprocessableRequestException.class,
				"INVALID_OFFER_PRICE");
		assertCode(() -> OfferTerms.of(-5, null, 500_000, true), UnprocessableRequestException.class,
				"INVALID_OFFER_PRICE");
	}

	@Test
	@DisplayName("TRX: the note is trimmed, blank is none, 300 characters pass and 301 are 400")
	void note() {
		assertThat(OfferTerms.of(1, "  Hẹn chiều nay  ", 10, true).note()).isEqualTo("Hẹn chiều nay");
		assertThat(OfferTerms.of(1, "   ", 10, true).note()).isNull();
		assertThat(OfferTerms.of(1, "x".repeat(300), 10, true).note()).hasSize(300);
		assertCode(() -> OfferTerms.of(1, "x".repeat(301), 10, true), InvalidRequestException.class,
				"VALIDATION_FAILED");
	}

}
