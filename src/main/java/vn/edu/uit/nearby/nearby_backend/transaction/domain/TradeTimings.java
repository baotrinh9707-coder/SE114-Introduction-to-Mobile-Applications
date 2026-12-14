package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.time.Duration;
import java.util.Objects;

/**
 * The trade timers of SRS table {@code tab:params}: {@code offer.ttl_hours},
 * {@code trade.accepted_ttl_days}, {@code trade.auto_confirm_hours},
 * {@code trade.sale_deny_hours}, {@code trade.late_cancel_hours},
 * {@code appointment.noshow_grace_minutes}, {@code trade.noshow_contest_hours},
 * {@code appointment.reminder_minutes} and {@code dispute.window_days}.
 */
public record TradeTimings(Duration offerTtl, Duration acceptedTtl, Duration autoConfirmAfter, Duration saleDenyWindow,
		Duration lateCancelWindow, Duration noShowGrace, Duration noShowContestWindow, Duration reminderLead,
		Duration disputeWindow) {

	public TradeTimings {
		Objects.requireNonNull(offerTtl, "offerTtl");
		Objects.requireNonNull(acceptedTtl, "acceptedTtl");
		Objects.requireNonNull(autoConfirmAfter, "autoConfirmAfter");
		Objects.requireNonNull(saleDenyWindow, "saleDenyWindow");
		Objects.requireNonNull(lateCancelWindow, "lateCancelWindow");
		Objects.requireNonNull(noShowGrace, "noShowGrace");
		Objects.requireNonNull(noShowContestWindow, "noShowContestWindow");
		Objects.requireNonNull(reminderLead, "reminderLead");
		Objects.requireNonNull(disputeWindow, "disputeWindow");
	}

	/**
	 * The values seeded from {@code tab:params}.
	 */
	public static TradeTimings defaults() {
		return new TradeTimings(Duration.ofHours(48), Duration.ofDays(7), Duration.ofHours(72), Duration.ofHours(72),
				Duration.ofHours(2), Duration.ofMinutes(30), Duration.ofHours(48), Duration.ofMinutes(60),
				Duration.ofDays(7));
	}

}
