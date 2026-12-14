package vn.edu.uit.nearby.nearby_backend.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Life of an Admin Console session (FR-AD-01: "phiên tối đa 8 giờ với thời gian chờ không
 * hoạt động 30 phút"; plan D17). A session is one ADMIN_WEB refresh token family: it is
 * idle when no refresh happened for longer than the idle timeout (the console refreshes
 * only on user activity), and over when the maximum duration since its login has passed.
 * Exactly at either limit it still counts.
 */
public record AdminSessionPolicy(Duration idleTimeout, Duration maxDuration) {

	public AdminSessionPolicy {
		Objects.requireNonNull(idleTimeout, "idleTimeout");
		Objects.requireNonNull(maxDuration, "maxDuration");
		if (idleTimeout.isNegative() || idleTimeout.isZero() || maxDuration.compareTo(idleTimeout) < 0) {
			throw new IllegalArgumentException("Need 0 < idle timeout <= maximum duration");
		}
	}

	/**
	 * @param startedAt the login that created the session
	 * @param lastRefreshedAt the login or the latest refresh
	 */
	public boolean isActiveAt(Instant startedAt, Instant lastRefreshedAt, Instant now) {
		boolean isIdle = now.isAfter(lastRefreshedAt.plus(idleTimeout));
		return !isIdle && !now.isAfter(endOf(startedAt));
	}

	public Instant endOf(Instant startedAt) {
		return startedAt.plus(maxDuration);
	}

	/**
	 * An access token never outlives its session.
	 */
	public Instant accessTokenExpiry(Instant startedAt, Instant now, Duration accessTokenTtl) {
		Instant regular = now.plus(accessTokenTtl);
		Instant end = endOf(startedAt);
		return regular.isBefore(end) ? regular : end;
	}

}
