package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus.DISMISSED;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus.IN_REVIEW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus.OPEN;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus.UPHELD;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("ReportStatus: report rows of tab:sm-moderation")
class ReportStatusTests {

	static Stream<Arguments> allowedEdges() {
		return Stream.of(Arguments.of(OPEN, IN_REVIEW), Arguments.of(OPEN, DISMISSED), Arguments.of(IN_REVIEW, UPHELD),
				Arguments.of(IN_REVIEW, DISMISSED));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("allowedEdges")
	void everyEdgeOfTheTableIsAllowed(ReportStatus from, ReportStatus to) {
		assertThat(from.canMoveTo(to)).isTrue();
	}

	@Test
	@DisplayName("no other edge exists; UPHELD and DISMISSED are final")
	void everyOtherEdgeIsRefused() {
		Set<String> allowed = new HashSet<>();
		allowedEdges().forEach(edge -> allowed.add(edge.get()[0] + ">" + edge.get()[1]));
		for (ReportStatus from : ReportStatus.values()) {
			for (ReportStatus to : ReportStatus.values()) {
				assertThat(from.canMoveTo(to)).as(from + " -> " + to).isEqualTo(allowed.contains(from + ">" + to));
			}
		}
		assertThat(UPHELD.isDecided()).isTrue();
		assertThat(DISMISSED.isDecided()).isTrue();
		assertThat(OPEN.isDecided()).isFalse();
		assertThat(IN_REVIEW.isDecided()).isFalse();
	}

}
