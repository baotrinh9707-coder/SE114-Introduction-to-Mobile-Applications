package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * The states of SRS table {@code tab:sm-appt}. PROPOSED and CONFIRMED are live: at most
 * one live appointment exists per transaction (DEC-TX-15).
 */
public enum AppointmentStatus {

	PROPOSED, CONFIRMED, DECLINED, SUPERSEDED, CANCELLED, DONE, NO_SHOW_REPORTED, NO_SHOW_CONFIRMED, DISPUTED;

	private static final Set<AppointmentStatus> LIVE = EnumSet.of(PROPOSED, CONFIRMED);

	public boolean isLive() {
		return LIVE.contains(this);
	}

}
