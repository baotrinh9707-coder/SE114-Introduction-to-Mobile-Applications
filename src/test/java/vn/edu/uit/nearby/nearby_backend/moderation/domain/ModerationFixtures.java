package vn.edu.uit.nearby.nearby_backend.moderation.domain;

import java.time.Instant;
import java.util.UUID;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.EvidenceKeys;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ListingTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.Report;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportDraft;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTarget;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReviewTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.UserTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Sanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;

public final class ModerationFixtures {

	public static final Instant NOW = Instant.parse("2026-12-01T03:00:00Z");

	public static final UUID REPORTER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

	public static final UUID TARGET_USER = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

	public static final UUID MODERATOR = UUID.fromString("00000000-0000-0000-0000-0000000000c3");

	public static final UUID OTHER_MODERATOR = UUID.fromString("00000000-0000-0000-0000-0000000000d4");

	public static final short REASON_ID = 1;

	private ModerationFixtures() {
	}

	public static Report openReport(ReportTargetType type) {
		return Report.open(new ReportDraft(REPORTER, REASON_ID, "Looks like a scam", EvidenceKeys.none()),
				targetOf(type), NOW);
	}

	public static Report reportInReview(ReportTargetType type) {
		Report report = openReport(type);
		report.claim(MODERATOR, NOW);
		return report;
	}

	public static ReportTarget targetOf(ReportTargetType type) {
		return switch (type) {
			case LISTING -> ReportTarget
				.of(new ListingTargetSnapshot(UUID.randomUUID(), TARGET_USER, "iPhone 12", "ACTIVE", 5_000_000), "{}");
			case USER -> ReportTarget.of(new UserTargetSnapshot(TARGET_USER, "Bob"), "{}");
			case REVIEW ->
				ReportTarget.of(new ReviewTargetSnapshot(UUID.randomUUID(), TARGET_USER, 1, "Bad", "PUBLISHED"), "{}");
			case MESSAGE -> new ReportTarget(ReportTargetType.MESSAGE, "42", TARGET_USER, "{}");
		};
	}

	public static Sanction sanction(SanctionType type, Integer durationDays) {
		return Sanction.issue(new NewSanction(TARGET_USER, type, durationDays, "Scam listing", null, MODERATOR), NOW);
	}

	public static Sanction suspension(int days) {
		return sanction(SanctionType.SUSPENSION, days);
	}

	public static Sanction warning() {
		return sanction(SanctionType.WARNING, null);
	}

}
