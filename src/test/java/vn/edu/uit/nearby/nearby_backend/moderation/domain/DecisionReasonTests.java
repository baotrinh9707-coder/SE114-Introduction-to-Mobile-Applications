package vn.edu.uit.nearby.nearby_backend.moderation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("DecisionReason: field rules MOD, plan D10")
class DecisionReasonTests {

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "   " })
	@DisplayName("a missing reason is 422 REASON_REQUIRED (FR-MD-02, UC-AD-06 E4)")
	void missingReasonIsRefused(String reason) {
		assertThatThrownBy(() -> DecisionReason.of(reason, 500)).isInstanceOf(UnprocessableRequestException.class)
			.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
	}

	@Test
	@DisplayName("the reason is stripped; exactly the maximum is accepted, one more character is 400")
	void lengthBoundary() {
		assertThat(DecisionReason.of("  spam  ", 500).text()).isEqualTo("spam");
		assertThat(DecisionReason.of("x".repeat(500), 500).text()).hasSize(500);
		assertThatThrownBy(() -> DecisionReason.of("x".repeat(501), 500)).isInstanceOf(InvalidRequestException.class)
			.hasFieldOrPropertyWithValue("code", "VALIDATION_FAILED");
	}

	@Test
	@DisplayName("the record itself never holds a blank reason")
	void constructorRefusesBlank() {
		assertThatThrownBy(() -> new DecisionReason(" ")).isInstanceOf(UnprocessableRequestException.class);
	}

}
