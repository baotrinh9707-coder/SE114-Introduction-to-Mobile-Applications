package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Duration;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeTimings;

/**
 * Typed access to the trade parameters (SRS table {@code tab:params}, seeded by V8 and
 * V17). Read on every call so a changed value applies without a restart.
 */
@Component
public class TradeParameters {

	private static final String OFFER_TTL_HOURS = "offer.ttl_hours";

	private static final String ACCEPTED_TTL_DAYS = "trade.accepted_ttl_days";

	private static final String AUTO_CONFIRM_HOURS = "trade.auto_confirm_hours";

	private static final String SALE_DENY_HOURS = "trade.sale_deny_hours";

	private static final String LATE_CANCEL_HOURS = "trade.late_cancel_hours";

	private static final String NOSHOW_GRACE_MINUTES = "appointment.noshow_grace_minutes";

	private static final String NOSHOW_CONTEST_HOURS = "trade.noshow_contest_hours";

	private static final String REMINDER_MINUTES = "appointment.reminder_minutes";

	private static final String DISPUTE_WINDOW_DAYS = "dispute.window_days";

	private final AppParameters parameters;

	TradeParameters(AppParameters parameters) {
		this.parameters = parameters;
	}

	public TradeTimings timings() {
		return new TradeTimings(hours(OFFER_TTL_HOURS), Duration.ofDays(parameters.getInt(ACCEPTED_TTL_DAYS)),
				hours(AUTO_CONFIRM_HOURS), hours(SALE_DENY_HOURS), hours(LATE_CANCEL_HOURS),
				minutes(NOSHOW_GRACE_MINUTES), hours(NOSHOW_CONTEST_HOURS), minutes(REMINDER_MINUTES),
				Duration.ofDays(parameters.getInt(DISPUTE_WINDOW_DAYS)));
	}

	private Duration hours(String key) {
		return Duration.ofHours(parameters.getInt(key));
	}

	private Duration minutes(String key) {
		return Duration.ofMinutes(parameters.getInt(key));
	}

}
