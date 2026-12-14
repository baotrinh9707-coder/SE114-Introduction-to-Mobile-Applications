package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.SourceEventId;
import vn.edu.uit.nearby.nearby_backend.moderation.AppealDecided;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeOpened;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeResolved;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeWithdrawn;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportDismissed;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportUpheld;
import vn.edu.uit.nearby.nearby_backend.moderation.SanctionIssued;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * FR-NT-01 moderation notifications (register NT-W4; moderation plan R3, R7): the
 * reporter learns every decision, the warned user the warning, the appellant the appeal
 * result and both parties each step of a dispute. Nothing sent to a reported user names
 * the report or the reporter. Each is keyed by its event, so a replay creates nothing
 * (FR-NT-04).
 */
@Component
class ModerationNotifications {

	static final String UPHELD_OUTCOME = "đã xác nhận vi phạm và xử lý";

	static final String DISMISSED_OUTCOME = "không phát hiện vi phạm";

	static final String TARGET_GONE_OUTCOME = "nội dung đã không còn tồn tại";

	static final String LIFTED_OUTCOME = "xử phạt đã được gỡ bỏ";

	static final String KEPT_OUTCOME = "xử phạt được giữ nguyên";

	private static final String WARNING = "WARNING";

	private static final String SANCTION_LIFTED = "SANCTION_LIFTED";

	private static final String UPHELD = "UPHELD";

	private final NotificationService notifications;

	private final TradeContext context;

	ModerationNotifications(NotificationService notifications, TradeContext context) {
		this.notifications = notifications;
		this.context = context;
	}

	@ApplicationModuleListener
	void onReportUpheld(ReportUpheld e) {
		notify(e.reporterId(), NotificationType.REPORT_RESULT, null, Map.of("outcome", UPHELD_OUTCOME),
				SourceEventId.of("ReportUpheld", e.reportId()));
	}

	@ApplicationModuleListener
	void onReportDismissed(ReportDismissed e) {
		notify(e.reporterId(), NotificationType.REPORT_RESULT, null,
				Map.of("outcome", e.bySystem() ? TARGET_GONE_OUTCOME : DISMISSED_OUTCOME),
				SourceEventId.of("ReportDismissed", e.reportId()));
	}

	@ApplicationModuleListener
	void onSanctionIssued(SanctionIssued e) {
		if (WARNING.equals(e.type())) {
			notify(e.userId(), NotificationType.SANCTION_WARNING, null, Map.of("reason", e.reason()),
					SourceEventId.of("SanctionIssued", e.sanctionId()));
		}
	}

	@ApplicationModuleListener
	void onAppealDecided(AppealDecided e) {
		notify(e.userId(), NotificationType.APPEAL_RESULT, null,
				Map.of("outcome", SANCTION_LIFTED.equals(e.outcome()) ? LIFTED_OUTCOME : KEPT_OUTCOME),
				SourceEventId.of("AppealDecided", e.appealId()));
	}

	@ApplicationModuleListener
	void onDisputeOpened(DisputeOpened e) {
		notifyDispute(e.againstUserId(), e.disputeId(), e.transactionId(), "đã được mở, hãy bổ sung bằng chứng",
				"DisputeOpened", e.occurredAt());
	}

	@ApplicationModuleListener
	void onDisputeResolved(DisputeResolved e) {
		String outcome = UPHELD.equals(e.outcome()) ? "khiếu nại được chấp nhận" : "khiếu nại không được chấp nhận";
		notifyDispute(e.raisedBy(), e.disputeId(), e.transactionId(), outcome, "DisputeResolved", e.occurredAt());
		notifyDispute(e.againstUserId(), e.disputeId(), e.transactionId(), outcome, "DisputeResolved", e.occurredAt());
	}

	@ApplicationModuleListener
	void onDisputeWithdrawn(DisputeWithdrawn e) {
		notifyDispute(e.againstUserId(), e.disputeId(), e.transactionId(), "đã được rút", "DisputeWithdrawn",
				e.occurredAt());
	}

	private void notifyDispute(UUID recipient, UUID disputeId, UUID transactionId, String outcome, String event,
			Instant at) {
		String listing = context.transaction(transactionId)
			.map(TransactionSnapshot::listingId)
			.map(context::listingTitle)
			.orElse("giao dịch");
		notify(recipient, NotificationType.DISPUTE_UPDATE, disputeId.toString(),
				Map.of("listing", listing, "outcome", outcome), SourceEventId.of(event, disputeId, recipient, at));
	}

	private void notify(UUID recipient, NotificationType type, @Nullable String targetId, Map<String, String> arguments,
			UUID sourceEventId) {
		notifications.notify(new Request(recipient, type, targetId, new HashMap<>(arguments), sourceEventId));
	}

}
