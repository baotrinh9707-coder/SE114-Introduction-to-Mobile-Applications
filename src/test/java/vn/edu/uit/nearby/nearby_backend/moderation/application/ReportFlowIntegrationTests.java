package vn.edu.uit.nearby.nearby_backend.moderation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import vn.edu.uit.nearby.nearby_backend.chat.domain.Conversation;
import vn.edu.uit.nearby.nearby_backend.chat.domain.MessageContent;
import vn.edu.uit.nearby.nearby_backend.chat.infrastructure.ConversationRepository;
import vn.edu.uit.nearby.nearby_backend.chat.infrastructure.MessageRepository;
import vn.edu.uit.nearby.nearby_backend.identity.AccountDeleted;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticMetric;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticValue;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsGranularity;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsSource;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;
import vn.edu.uit.nearby.nearby_backend.listing.ListingStatusChanged;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.BulkDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.Decision;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.QueueFilter;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.QueueItem;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.ReportDetail;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.ReportOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportService.MyReportView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportService.NewReport;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * UC-SP-01 (FR-MD-01) and UC-AD-02 (FR-MD-02, FR-MD-03) against PostgreSQL, with the real
 * listing, reputation, chat and identity facades.
 */
@IntegrationTest
class ReportFlowIntegrationTests extends ModerationTestSupport {

	private static final Duration WAIT = Duration.ofSeconds(10);

	@Autowired
	ReportService reports;

	@Autowired
	ReportQueue queue;

	@Autowired
	ConversationRepository conversations;

	@Autowired
	MessageRepository messages;

	@Autowired
	List<StatisticsSource> statistics;

	private ReportDetail claimed(UUID reportId) {
		return queue.claim(moderator, reportId, queue.detail(reportId).report().version());
	}

	private ReportDetail decide(UUID reportId, ReportOutcome outcome, ReportAction action, Integer days,
			String reason) {
		long version = claimed(reportId).report().version();
		return queue.decide(reportId, new Decision(moderator, version, outcome, action, days, reason));
	}

	private long penalties(UUID reportId) {
		return jdbc.sql("SELECT count(*) FROM reputation_penalties WHERE kind = 'REPORT' AND source_id = :id")
			.param("id", reportId)
			.query(Long.class)
			.single();
	}

	@Nested
	@DisplayName("UC-SP-01: filing a report (FR-MD-01)")
	class Filing {

		@Test
		@DisplayName("main flow: an OPEN report with the listing snapshot as evidence, the seller as target user")
		void reportsAListing() {
			UUID reporter = user();
			UUID seller = user();
			UUID listing = listing(seller);

			MyReportView report = reports.create(listingReport(reporter, listing));

			assertThat(report.status()).isEqualTo("OPEN");
			assertThat(report.reasonCode()).isEqualTo("SCAM");
			ReportDetail detail = queue.detail(report.id());
			assertThat(detail.report().targetUserId()).isEqualTo(seller);
			assertThat(detail.targetSnapshot()).containsEntry("targetType", "LISTING")
				.containsEntry("title", "Xe đạp")
				.doesNotContainValue(reporter.toString());
		}

		@Test
		@DisplayName("FR-MD-01: up to three cleaned photos are kept; a photo is used once")
		void attachesEvidencePhotos() {
			UUID reporter = user();
			UUID first = readyImage(reporter);
			UUID second = readyImage(reporter);
			NewReport request = new NewReport(reporter, ReportTargetType.LISTING, listing(user()).toString(),
					reasonId("SCAM"), null, List.of(first, second));

			MyReportView report = reports.create(request);

			assertThat(queue.detail(report.id()).evidenceUrls()).hasSize(2)
				.allMatch(url -> url.contains("evidence-images/"));
			BusinessException reused = catchThrowableOfType(BusinessException.class,
					() -> reports.create(new NewReport(reporter, ReportTargetType.USER, user().toString(),
							reasonId("SCAM"), null, List.of(first))));
			assertThat(reused.getCode()).isEqualTo(ErrorCodes.IMAGE_INVALID);
		}

		@Test
		@DisplayName("E3: a user cannot report their own listing (422 SELF_REPORT_NOT_ALLOWED)")
		void refusesSelfReport() {
			UUID seller = user();

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> reports.create(listingReport(seller, listing(seller))));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.SELF_REPORT_NOT_ALLOWED);
		}

		@Test
		@DisplayName("E1 / plan R1: the same target twice within 24 hours is 409 REPORT_DUPLICATE")
		void refusesDuplicate() {
			UUID reporter = user();
			UUID listing = listing(user());
			reports.create(listingReport(reporter, listing));

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> reports.create(listingReport(reporter, listing)));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.REPORT_DUPLICATE);
		}

		@Test
		@DisplayName("E2: the 11th report within 24 hours is 429 RATE_LIMITED (report.max_per_day = 10)")
		void limitsReportsPerDay() {
			UUID reporter = user();
			IntStream.range(0, 10).forEach(i -> reports.create(listingReport(reporter, listing(user()))));

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> reports.create(listingReport(reporter, listing(user()))));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.RATE_LIMITED);
		}

		@Test
		@DisplayName("E4: a deleted listing is 404 LISTING_NOT_FOUND")
		void refusesDeletedTarget() {
			UUID listing = listing(user());
			jdbc.sql("UPDATE listings SET status = 'DELETED' WHERE id = :id").param("id", listing).update();

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> reports.create(listingReport(user(), listing)));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.LISTING_NOT_FOUND);
		}

		@Test
		@DisplayName("plan R20: a reason that does not fit the target type is 400 VALIDATION_FAILED")
		void refusesReasonOfAnotherTarget() {
			NewReport request = new NewReport(user(), ReportTargetType.USER, user().toString(),
					reasonId("PROHIBITED_ITEM"), null, List.of());

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> reports.create(request));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.VALIDATION_FAILED);
		}

		@Test
		@DisplayName("CH-W2 / A1: a message report keeps the message and the 20 before it, marked only by author")
		void reportsAMessage() {
			UUID buyer = user();
			UUID seller = user();
			Conversation conversation = conversations.insertIfAbsent(listing(seller), buyer, seller, Instant.now())
				.conversation();
			IntStream.range(0, 22)
				.forEach(i -> messages.insert(conversation.id(), i % 2 == 0 ? seller : buyer,
						MessageContent.text("tin " + i, 1000), UUID.randomUUID(), Instant.now()));
			long reported = messages
				.insert(conversation.id(), seller, MessageContent.text("Chuyển cọc trước", 1000), UUID.randomUUID(),
						Instant.now())
				.message()
				.id();

			MyReportView report = reports.create(new NewReport(buyer, ReportTargetType.MESSAGE,
					String.valueOf(reported), reasonId("SCAM"), null, List.of()));

			ReportDetail detail = queue.detail(report.id());
			assertThat(detail.report().targetUserId()).isEqualTo(seller);
			assertThat((List<?>) detail.targetSnapshot().get("previous")).hasSize(20);
			assertThat(detail.targetSnapshot().toString()).doesNotContain(buyer.toString());
		}

		@Test
		@DisplayName("FR-MD-02: the reporter sees the status of their reports, newest first")
		void listsMyReports() {
			UUID reporter = user();
			MyReportView older = reports.create(listingReport(reporter, listing(user())));
			MyReportView newer = reports.create(listingReport(reporter, listing(user())));

			assertThat(reports.mine(reporter, null, 10).items()).extracting(MyReportView::id)
				.containsExactly(newer.id(), older.id());
		}

	}

	@Nested
	@DisplayName("UC-AD-02: the report queue (FR-MD-02)")
	class Queue {

		@Test
		@DisplayName("steps 2–8: claim, uphold with REMOVE_LISTING (LS-W9); one audit row; −5 applied once")
		void upholdsAndRemovesListing() {
			UUID seller = user();
			UUID listing = listing(seller);
			UUID reportId = reports.create(listingReport(user(), listing)).id();

			ReportDetail decided = decide(reportId, ReportOutcome.UPHELD, ReportAction.REMOVE_LISTING, null,
					"Lừa đảo rõ ràng");

			assertThat(decided.report().status()).isEqualTo(ReportStatus.UPHELD);
			assertThat(listingStatus(listing)).isEqualTo("REMOVED");
			assertThat(auditRows("REPORT_UPHELD", reportId)).isOne();
			await().atMost(WAIT).untilAsserted(() -> assertThat(queue.detail(reportId).penaltyApplied()).isTrue());
			assertThat(penalties(reportId)).isOne();
		}

		@Test
		@DisplayName("A4 / R5: SUSPEND 7 days suspends the account through identity")
		void suspendsTheTarget() {
			UUID seller = user();
			UUID reportId = reports.create(listingReport(user(), listing(seller))).id();

			decide(reportId, ReportOutcome.UPHELD, ReportAction.SUSPEND, 7, "Tái phạm");

			assertThat(accountStatus(seller)).isEqualTo("SUSPENDED");
			assertThat(queue.detail(reportId).targetUserSanctions()).hasSize(1);
		}

		@Test
		@DisplayName("A4: an account action on a staff account is 403 ADMIN_TARGET_FORBIDDEN")
		void refusesAccountActionOnStaff() {
			UUID staff = admin();
			UUID reportId = reports
				.create(new NewReport(user(), ReportTargetType.USER, staff.toString(), reasonId("HARASSMENT"), null,
						List.of()))
				.id();
			long version = claimed(reportId).report().version();

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> queue.decide(reportId,
					new Decision(moderator, version, ReportOutcome.UPHELD, ReportAction.BAN, null, "Quấy rối")));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.ADMIN_TARGET_FORBIDDEN);
		}

		@Test
		@DisplayName("E2: a decision without a reason is 422 REASON_REQUIRED")
		void requiresReason() {
			UUID reportId = reports.create(listingReport(user(), listing(user()))).id();
			long version = claimed(reportId).report().version();

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> queue.decide(reportId,
					new Decision(moderator, version, ReportOutcome.DISMISSED, null, null, "  ")));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.REASON_REQUIRED);
		}

		@Test
		@DisplayName("E1: a stale version or a second decision is 409 VERSION_CONFLICT")
		void refusesStaleDecision() {
			UUID reportId = reports.create(listingReport(user(), listing(user()))).id();
			long version = claimed(reportId).report().version();
			queue.decide(reportId,
					new Decision(moderator, version, ReportOutcome.DISMISSED, null, null, "Không vi phạm"));

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> queue.decide(reportId,
					new Decision(moderator, version, ReportOutcome.DISMISSED, null, null, "Lần hai")));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.VERSION_CONFLICT);
		}

		@Test
		@DisplayName("R5: HIDE_REVIEW on a listing report is 422 INVALID_REPORT_ACTION")
		void refusesActionOfAnotherTarget() {
			UUID reportId = reports.create(listingReport(user(), listing(user()))).id();
			long version = claimed(reportId).report().version();

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> queue.decide(reportId,
					new Decision(moderator, version, ReportOutcome.UPHELD, ReportAction.HIDE_REVIEW, null, "x")));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.INVALID_REPORT_ACTION);
		}

		@Test
		@DisplayName("A1: one decision for every report of a target; one audit row each, the action once")
		void decidesInBulk() {
			UUID listing = listing(user());
			List<UUID> ids = IntStream.range(0, 3)
				.mapToObj(i -> reports.create(listingReport(user(), listing)).id())
				.toList();
			Map<UUID, Long> versions = ids.stream()
				.collect(Collectors.toMap(id -> id, id -> claimed(id).report().version()));

			List<QueueItem> decided = queue.decideBulk(new BulkDecision(moderator, versions, ReportOutcome.UPHELD,
					ReportAction.REMOVE_LISTING, null, "Hàng cấm"));

			assertThat(decided).extracting(QueueItem::status).containsOnly(ReportStatus.UPHELD);
			assertThat(ids).allMatch(id -> auditRows("REPORT_UPHELD", id) == 1);
			assertThat(listingStatus(listing)).isEqualTo("REMOVED");
		}

		@Test
		@DisplayName("A3: reassigning a claimed report needs a reason and is audited")
		void reassigns() {
			UUID reportId = reports.create(listingReport(user(), listing(user()))).id();
			long version = claimed(reportId).report().version();

			ReportDetail moved = queue.reassign(moderator, reportId, version, otherModerator, "Chuyển ca");

			assertThat(moved.report().assignedTo()).isEqualTo(otherModerator);
			assertThat(auditRows("REPORT_REASSIGNED", reportId)).isOne();
		}

		@Test
		@DisplayName("W03 lists OPEN reports oldest first and filters by target type")
		void pagesTheQueue() {
			UUID reportId = reports
				.create(new NewReport(user(), ReportTargetType.USER, user().toString(), reasonId("SPAM"), null,
						List.of()))
				.id();

			List<QueueItem> items = queue
				.page(new QueueFilter(ReportStatus.OPEN, ReportTargetType.USER, null, null), null, 100)
				.items();

			assertThat(items).extracting(QueueItem::id).contains(reportId);
			assertThat(items).extracting(QueueItem::targetType).containsOnly(ReportTargetType.USER);
			assertThat(items).extracting(QueueItem::createdAt).isSorted();
		}

	}

	@Nested
	@DisplayName("A2 / plan R6: a deleted target dismisses its OPEN reports")
	class AutoDismiss {

		@Test
		void deletedListing() {
			UUID seller = user();
			UUID listing = listing(seller);
			UUID reportId = reports.create(listingReport(user(), listing)).id();

			deliver(new ListingStatusChanged(listing, seller, "ACTIVE", "DELETED", Instant.now()));

			await().atMost(WAIT)
				.untilAsserted(
						() -> assertThat(queue.detail(reportId).report().status()).isEqualTo(ReportStatus.DISMISSED));
			assertThat(auditRows("REPORT_DISMISSED", reportId)).isOne();
		}

		@Test
		void deletedAccount() {
			UUID target = user();
			UUID reportId = reports
				.create(new NewReport(user(), ReportTargetType.USER, target.toString(), reasonId("SPAM"), null,
						List.of()))
				.id();

			deliver(new AccountDeleted(target, Instant.now()));

			await().atMost(WAIT)
				.untilAsserted(
						() -> assertThat(queue.detail(reportId).report().status()).isEqualTo(ReportStatus.DISMISSED));
		}

	}

	@Test
	@DisplayName("AD-W1 / FR-AD-04: W02 counts the reports filed per day")
	void countsReportsForStatistics() {
		reports.create(listingReport(user(), listing(user())));
		LocalDate today = LocalDate.now(StatisticsWindow.ZONE);
		StatisticsWindow window = new StatisticsWindow(today.minusDays(1), today.plusDays(1),
				StatisticsGranularity.DAY);

		List<StatisticValue> values = statistics.stream().flatMap(source -> source.collect(window).stream()).toList();

		assertThat(values).filteredOn(value -> value.metric() == StatisticMetric.REPORTS)
			.extracting(StatisticValue::value)
			.allMatch(count -> count > 0)
			.isNotEmpty();
	}

}
