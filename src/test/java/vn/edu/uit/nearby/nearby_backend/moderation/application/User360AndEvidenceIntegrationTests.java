package vn.edu.uit.nearby.nearby_backend.moderation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import vn.edu.uit.nearby.nearby_backend.identity.StatisticMetric;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticValue;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsGranularity;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsSource;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;
import vn.edu.uit.nearby.nearby_backend.moderation.application.EvidenceImageService.EvidenceImageView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.EvidenceImageService.UploadTicket;
import vn.edu.uit.nearby.nearby_backend.moderation.application.User360Service.User360;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.constant.StorageKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.support.TestImages;

/**
 * UC-AD-07 (FR-MD-09, plan R14, MD-W3) and the evidence photo pipeline (FR-MD-01 "≤ 3
 * ảnh", plan D9, NFR-31).
 */
@IntegrationTest
class User360AndEvidenceIntegrationTests extends ModerationTestSupport {

	@Autowired
	User360Service user360;

	@Autowired
	ReportService reports;

	@Autowired
	SanctionService sanctions;

	@Autowired
	ModerationJobs jobs;

	private UUID verificationAttempt(UUID userId, boolean purged) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO area_verifications (id, user_id, kind, result, reported_location, grid_cell, accuracy_m,
				                                fix_time, mock_flag, idempotency_key, location_purged_at)
				VALUES (:id, :user, 'INITIAL', 'ACCEPTED',
				        CASE WHEN :purged THEN NULL ELSE ST_GeogFromText('POINT(106.7009 10.7769)') END,
				        'w3gv2', 12, now(), FALSE, :key, CASE WHEN :purged THEN now() END)""")
			.param("id", id)
			.param("user", userId)
			.param("purged", purged)
			.param("key", UUID.randomUUID())
			.update();
		jdbc.sql("""
				INSERT INTO device_signals (id, area_verification_id, user_id, signal_code, severity, detected_at)
				VALUES (:id, :attempt, :user, 'DEV_OPTIONS', 'SOFT', now())""")
			.param("id", UUID.randomUUID())
			.param("attempt", id)
			.param("user", userId)
			.update();
		return id;
	}

	@Nested
	@DisplayName("UC-AD-07: User 360 (FR-MD-09)")
	class User360View {

		@Test
		@DisplayName("profile, sanctions, reports by and about, transactions, area history and signals; one audit row")
		void showsEverySection() {
			UUID userId = user();
			UUID other = user();
			reports.create(listingReport(userId, listing(other)));
			reports.create(listingReport(other, listing(userId)));
			sanctions.issue(new NewSanction(userId, SanctionType.WARNING, null, "Spam", null, moderator));
			transaction(userId, other, "ACCEPTED");
			verificationAttempt(userId, false);

			User360 view = user360.open(moderator, userId);

			assertThat(view.profile().id()).isEqualTo(userId);
			assertThat(view.sanctions()).hasSize(1);
			assertThat(view.reportsFiled()).hasSize(1);
			assertThat(view.reportsAbout()).hasSize(1);
			assertThat(view.transactions()).hasSize(1);
			assertThat(view.areaVerifications()).singleElement().satisfies(attempt -> {
				assertThat(attempt.latitude()).isNotNull();
				assertThat(attempt.signals()).singleElement()
					.satisfies(signal -> assertThat(signal.code()).isEqualTo("DEV_OPTIONS"));
			});
			assertThat(auditRows("USER_360_VIEWED", userId)).isOne();
		}

		@Test
		@DisplayName("BR-05: after the 90-day purge the exact point is gone; the attempt stays")
		void hidesPurgedCoordinates() {
			UUID userId = user();
			verificationAttempt(userId, true);

			assertThat(user360.open(moderator, userId).areaVerifications()).singleElement().satisfies(attempt -> {
				assertThat(attempt.latitude()).isNull();
				assertThat(attempt.locationPurgedAt()).isNotNull();
			});
		}

		@Test
		@DisplayName("an unknown user is 404 USER_NOT_FOUND and writes no audit row")
		void unknownUser() {
			UUID unknown = UUID.randomUUID();

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> user360.open(moderator, unknown));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.USER_NOT_FOUND);
			assertThat(auditRows("USER_360_VIEWED", unknown)).isZero();
		}

	}

	@Nested
	@DisplayName("W02 reports count (FR-AD-04, register AD-W1)")
	class ReportsStatistic {

		@Autowired
		List<StatisticsSource> sources;

		@Test
		@DisplayName("REPORTS for today equals the reports created today, read straight from the table")
		void countsReports() {
			UUID reporter = user();
			reports.create(listingReport(reporter, listing(user())));
			reports.create(listingReport(reporter, listing(user())));
			LocalDate today = LocalDate.now(StatisticsWindow.ZONE);
			StatisticsWindow window = new StatisticsWindow(today, today, StatisticsGranularity.DAY);

			long reported = sources.stream()
				.flatMap(source -> source.collect(window).stream())
				.filter(value -> value.metric() == StatisticMetric.REPORTS)
				.mapToLong(StatisticValue::value)
				.sum();

			long direct = jdbc.sql("SELECT count(*) FROM reports WHERE created_at >= :start AND created_at < :end")
				.param("start", java.sql.Timestamp.from(window.startInclusive()))
				.param("end", java.sql.Timestamp.from(window.endExclusive()))
				.query(Long.class)
				.single();
			assertThat(reported).isEqualTo(direct).isGreaterThanOrEqualTo(2);
		}

	}

	@Nested
	@DisplayName("Evidence photos (plan D9)")
	class EvidencePhotos {

		@Test
		@DisplayName("NFR-31: upload-complete re-encodes to WebP, removes the original, and is safe to repeat")
		void cleansThePhoto() {
			UUID owner = user();
			UUID imageId = readyImage(owner);

			EvidenceImageView again = evidence.completeUpload(owner, imageId);

			assertThat(again.status()).isEqualTo("READY");
			assertThat(again.url()).contains(StorageKeyPrefixes.EVIDENCE_IMAGES).contains(".webp");
		}

		@Test
		@DisplayName("a file that is not an image is REJECTED with 400 INVALID_IMAGE")
		void rejectsNonImage() {
			UUID owner = user();
			UploadTicket ticket = evidence.requestUpload(owner, "image/jpeg", 2_000);
			String url = ticket.uploadUrl();
			storage.simulateUpload(url.substring(url.indexOf(StorageKeyPrefixes.EVIDENCE_INCOMING), url.indexOf('?')),
					"image/jpeg", "not an image".getBytes());

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> evidence.completeUpload(owner, ticket.imageId()));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.INVALID_IMAGE);
			assertThat(evidence.view(owner, ticket.imageId()).status()).isEqualTo("REJECTED");
		}

		@Test
		@DisplayName("FR-ID-18: another user's photo is 404 IMAGE_NOT_FOUND")
		void hidesOthersPhotos() {
			UUID imageId = readyImage(user());

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> evidence.view(user(), imageId));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.IMAGE_NOT_FOUND);
		}

		@Test
		@DisplayName("a declared size over image.max_bytes is refused before upload")
		void refusesOversize() {
			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> evidence.requestUpload(user(), "image/png", 50_000_000));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.INVALID_IMAGE);
		}

		@Test
		@DisplayName("the hourly cleanup removes photos never attached after upload.orphan_ttl_hours, not used ones")
		void removesOrphans() {
			UUID owner = user();
			UUID orphan = readyImage(owner);
			UUID used = readyImage(owner);
			reports.create(new ReportService.NewReport(owner,
					vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType.USER, user().toString(),
					reasonId("SPAM"), null, List.of(used)));

			jobs.removeOrphanImagesAt(Instant.now().plus(Duration.ofHours(25)));

			assertThat(catchThrowableOfType(BusinessException.class, () -> evidence.view(owner, orphan)).getCode())
				.isEqualTo(ErrorCodes.IMAGE_NOT_FOUND);
			assertThat(evidence.view(owner, used).status()).isEqualTo("READY");
		}

		@Test
		@DisplayName("PNG uploads are accepted and cleaned too")
		void acceptsPng() {
			UUID owner = user();
			UploadTicket ticket = evidence.requestUpload(owner, "image/png", 2_000);
			String url = ticket.uploadUrl();
			storage.simulateUpload(url.substring(url.indexOf(StorageKeyPrefixes.EVIDENCE_INCOMING), url.indexOf('?')),
					"image/png", TestImages.png(40, 40));

			assertThat(evidence.completeUpload(owner, ticket.imageId()).status()).isEqualTo("READY");
		}

	}

}
