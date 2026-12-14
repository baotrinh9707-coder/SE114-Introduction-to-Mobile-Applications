package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.REPORTER;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.TARGET_USER;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.MessageTargetSnapshot.SnapshotMessage;

@DisplayName("TargetSnapshot: FR-MD-01 target_snapshot, UC-SP-01 A1")
class TargetSnapshotTests {

	private static final UUID LISTING = UUID.fromString("00000000-0000-0000-0000-00000000e001");

	private static final UUID REVIEW = UUID.fromString("00000000-0000-0000-0000-00000000e002");

	static Stream<TargetSnapshot> snapshots() {
		return Stream.of(new ListingTargetSnapshot(LISTING, TARGET_USER, "iPhone 12", "ACTIVE", 5_000_000),
				new UserTargetSnapshot(TARGET_USER, "Bob"),
				new ReviewTargetSnapshot(REVIEW, TARGET_USER, 1, "Rude buyer", "PUBLISHED"),
				messageSnapshot(conversation(25)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("snapshots")
	@DisplayName("every snapshot names its type and owner and holds nothing about the reporter (plan R3)")
	void noReporterData(TargetSnapshot snapshot) {
		Map<String, Object> document = snapshot.toDocument();

		assertThat(snapshot.targetUserId()).isEqualTo(TARGET_USER);
		assertThat(document).containsEntry("targetType", snapshot.targetType().name());
		assertThat(document.toString()).doesNotContain(REPORTER.toString()).doesNotContainIgnoringCase("reporter");
	}

	@Test
	@DisplayName("each type has its own target id: UUID text, or the message number")
	void targetIds() {
		assertThat(new ListingTargetSnapshot(LISTING, TARGET_USER, "t", "ACTIVE", 0).targetId())
			.isEqualTo(LISTING.toString());
		assertThat(new UserTargetSnapshot(TARGET_USER, "Bob").targetId()).isEqualTo(TARGET_USER.toString());
		assertThat(new ReviewTargetSnapshot(REVIEW, TARGET_USER, 5, null, "PUBLISHED").targetId())
			.isEqualTo(REVIEW.toString());
		assertThat(messageSnapshot(conversation(3)).targetId()).isEqualTo("3");
		assertThat(ReportTarget.of(new UserTargetSnapshot(TARGET_USER, "Bob"), "{}"))
			.isEqualTo(new ReportTarget(ReportTargetType.USER, TARGET_USER.toString(), TARGET_USER, "{}"));
	}

	@Test
	@DisplayName("a MESSAGE snapshot keeps the last 20 previous messages of 25, oldest first (A1)")
	void keepsLastTwentyPrevious() {
		MessageTargetSnapshot snapshot = messageSnapshot(conversation(26));

		assertThat(snapshot.previous()).hasSize(MessageTargetSnapshot.MAX_PREVIOUS);
		assertThat(snapshot.previous()).extracting(SnapshotMessage::id)
			.containsExactlyElementsOf(LongStream.rangeClosed(6, 25).boxed().toList());
		assertThat((List<?>) snapshot.toDocument().get("previous")).hasSize(20);
	}

	@Test
	@DisplayName("exactly 20 previous messages are all kept; none is fine too")
	void twentyOrFewer() {
		assertThat(messageSnapshot(conversation(21)).previous()).hasSize(20);
		assertThat(messageSnapshot(conversation(1)).previous()).isEmpty();
	}

	@Test
	@DisplayName("context lines only say whether the reported user wrote them")
	void contextLinesHideTheOtherMember() {
		MessageTargetSnapshot snapshot = messageSnapshot(conversation(3));

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> previous = (List<Map<String, Object>>) snapshot.toDocument().get("previous");

		assertThat(previous).extracting(line -> line.get("fromReportedUser")).containsExactly(true, false);
		assertThat(snapshot.toDocument()).containsEntry("authorId", TARGET_USER.toString());
	}

	@Test
	@DisplayName("a SYSTEM message cannot be reported: it has no author")
	void systemMessageHasNoAuthor() {
		SnapshotMessage system = new SnapshotMessage(9, null, "SYSTEM", "Giao dịch đã hoàn tất", NOW);

		assertThatThrownBy(() -> new MessageTargetSnapshot(system, LISTING, List.of()))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static MessageTargetSnapshot messageSnapshot(List<SnapshotMessage> conversation) {
		SnapshotMessage reported = conversation.getLast();
		return new MessageTargetSnapshot(reported, LISTING, conversation.subList(0, conversation.size() - 1));
	}

	/**
	 * Messages 1..count, alternating reporter and reported user; the last one is by the
	 * reported user.
	 */
	private static List<SnapshotMessage> conversation(int count) {
		return LongStream.rangeClosed(1, count)
			.mapToObj(id -> new SnapshotMessage(id, (count - id) % 2 == 0 ? TARGET_USER : REPORTER, "TEXT",
					"message " + id, NOW.minusSeconds(count - id)))
			.toList();
	}

}
