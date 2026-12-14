package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

@DisplayName("EvidenceKeys: FR-MD-01 at most 3 evidence images")
class EvidenceKeysTests {

	@Test
	@DisplayName("three images are accepted, a fourth is 400 VALIDATION_FAILED")
	void atMostThree() {
		assertThat(new EvidenceKeys(List.of("a", "b", "c")).keys()).hasSize(3);
		assertThatThrownBy(() -> new EvidenceKeys(List.of("a", "b", "c", "d")))
			.isInstanceOf(InvalidRequestException.class)
			.hasFieldOrPropertyWithValue("code", "VALIDATION_FAILED");
	}

	@Test
	@DisplayName("a key with a character outside the issued alphabet is refused")
	void keysAreIssuedOnes() {
		assertThatThrownBy(() -> new EvidenceKeys(List.of("a\",\"b"))).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> new EvidenceKeys(List.of(""))).isInstanceOf(InvalidRequestException.class);
	}

	@Test
	@DisplayName("the JSON array round-trips; null and [] mean none")
	void jsonRoundTrip() {
		EvidenceKeys keys = new EvidenceKeys(List.of("evidence-images/1.webp", "evidence-images/2_b-c.webp"));

		assertThat(keys.toJson()).isEqualTo("[\"evidence-images/1.webp\",\"evidence-images/2_b-c.webp\"]");
		assertThat(EvidenceKeys.fromJson(keys.toJson())).isEqualTo(keys);
		assertThat(EvidenceKeys.fromJson("[ \"x\" , \"y\" ]").keys()).containsExactly("x", "y");
		assertThat(EvidenceKeys.fromJson(null)).isEqualTo(EvidenceKeys.none());
		assertThat(EvidenceKeys.fromJson("[]")).isEqualTo(EvidenceKeys.none());
		assertThat(EvidenceKeys.none().toJson()).isEqualTo("[]");
	}

}
