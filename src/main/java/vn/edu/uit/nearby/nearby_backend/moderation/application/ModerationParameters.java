package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Duration;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportQuota;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealRules;
import vn.edu.uit.nearby.nearby_backend.shared.storage.ImageUploadPolicy;

/**
 * Typed access to the moderation keys of {@code tab:params} (seeded by V19 and V20). Read
 * on every call so a changed value applies without a restart.
 */
@Component
public class ModerationParameters {

	private static final String REPORT_MAX_PER_DAY = "report.max_per_day";

	private static final String REPORT_DUPLICATE_WINDOW_HOURS = "report.duplicate_window_hours";

	private static final String APPEAL_WINDOW_DAYS = "appeal.window_days";

	private static final String DISPUTE_WINDOW_DAYS = "dispute.window_days";

	private static final String IMAGE_MAX_BYTES = "image.max_bytes";

	private static final String ORPHAN_TTL_HOURS = "upload.orphan_ttl_hours";

	private final AppParameters parameters;

	ModerationParameters(AppParameters parameters) {
		this.parameters = parameters;
	}

	public ReportQuota reportQuota() {
		return new ReportQuota(parameters.getInt(REPORT_MAX_PER_DAY),
				Duration.ofHours(parameters.getInt(REPORT_DUPLICATE_WINDOW_HOURS)));
	}

	public AppealRules appealRules() {
		return new AppealRules(Duration.ofDays(parameters.getInt(APPEAL_WINDOW_DAYS)));
	}

	public Duration disputeWindow() {
		return Duration.ofDays(parameters.getInt(DISPUTE_WINDOW_DAYS));
	}

	public ImageUploadPolicy imageUploadPolicy() {
		return new ImageUploadPolicy(parameters.getInt(IMAGE_MAX_BYTES));
	}

	/**
	 * How long an evidence photo may stay unused before the hourly cleanup removes it.
	 */
	public Duration orphanImageTtl() {
		return Duration.ofHours(parameters.getInt(ORPHAN_TTL_HOURS));
	}

}
