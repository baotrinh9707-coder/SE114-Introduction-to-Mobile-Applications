package vn.edu.uit.nearby.nearby_backend.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserActivityStore;
import vn.edu.uit.nearby.nearby_backend.shared.constant.RedisKeyPrefixes;

/**
 * Stamps the last authenticated request of a user (ch4 {@code users.last_active_at}: "cập
 * nhật ≤ 1 lần/5 phút") and the day it fell on, Vietnam time, for the DAU of FR-AD-04
 * (plan D13). A Redis key per user and day holds the throttle, so the first request of a
 * day always counts. Failures are logged and never fail the request.
 */
@Slf4j
@Component
public class ActivityTracker {

	private static final Duration THROTTLE = Duration.ofMinutes(5);

	private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

	private static final String STAMPED = "1";

	private final StringRedisTemplate redis;

	private final UserActivityStore activity;

	private final Clock clock;

	public ActivityTracker(StringRedisTemplate redis, UserActivityStore activity, Clock clock) {
		this.redis = redis;
		this.activity = activity;
		this.clock = clock;
	}

	public void touch(UUID userId) {
		Instant now = clock.instant();
		LocalDate day = now.atZone(VIETNAM).toLocalDate();
		try {
			String key = RedisKeyPrefixes.ACTIVITY_THROTTLE + userId + ":" + day;
			if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, STAMPED, THROTTLE))) {
				activity.recordActivity(userId, now, day);
			}
		}
		catch (DataAccessException ex) {
			log.warn("Activity of user {} not recorded: {}", userId, ex.getMessage());
		}
	}

}
