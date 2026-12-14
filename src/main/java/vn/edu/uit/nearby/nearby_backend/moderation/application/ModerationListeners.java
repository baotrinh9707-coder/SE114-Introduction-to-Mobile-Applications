package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AccountDeleted;
import vn.edu.uit.nearby.nearby_backend.listing.ListingStatusChanged;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportUpheld;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.ModerationPenalties;

/**
 * After-commit reactions of moderation, each safe to run twice: the −5 report penalty
 * once per upheld report (FR-MD-03, plan D8), and OPEN reports of a deleted listing or
 * account dismissed by the system (UC-AD-02 A2, plan R6).
 */
@Component
class ModerationListeners {

	private static final String DELETED = "DELETED";

	private final ReportRepository reports;

	private final ReportQueue queue;

	private final ModerationPenalties penalties;

	private final Clock clock;

	ModerationListeners(ReportRepository reports, ReportQueue queue, ModerationPenalties penalties, Clock clock) {
		this.reports = reports;
		this.queue = queue;
		this.penalties = penalties;
		this.clock = clock;
	}

	@ApplicationModuleListener
	void on(ReportUpheld event) {
		reports.findLockedById(event.reportId())
			.filter(report -> report.markPenaltyApplied(clock.instant()))
			.ifPresent(report -> {
				penalties.applyReportPenalty(report.getId(), report.getTargetUserId());
				reports.save(report);
			});
	}

	@ApplicationModuleListener
	void on(ListingStatusChanged event) {
		if (DELETED.equals(event.toStatus())) {
			queue.dismissBecauseTargetDeleted(
					reports.findOpenIdsOnTarget(ReportTargetType.LISTING, event.listingId().toString()));
		}
	}

	@ApplicationModuleListener
	void on(AccountDeleted event) {
		queue.dismissBecauseTargetDeleted(reports.findOpenIdsAboutUser(event.userId()));
	}

}
