package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.application.port.AdminSignInState;
import vn.edu.uit.nearby.nearby_backend.shared.constant.RedisKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.security.JwtProperties;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;

/**
 * Redis keys of the admin sign-in. A used TOTP step only matters while its code could
 * still be accepted (three steps); a revoked session only while one of its access tokens
 * could still be valid.
 */
@Component
public class RedisAdminSignInState implements AdminSignInState {

	private static final Duration USED_STEP_TTL = Duration.ofMinutes(2);

	private static final String REVOKED = "1";

	private final StringRedisTemplate redis;

	private final JwtProperties jwtProperties;

	public RedisAdminSignInState(StringRedisTemplate redis, JwtProperties jwtProperties) {
		this.redis = redis;
		this.jwtProperties = jwtProperties;
	}

	@Override
	public void savePendingSecret(String enrollmentToken, String base32Secret, Duration ttl) {
		redis.opsForValue().set(pendingKey(enrollmentToken), base32Secret, ttl);
	}

	@Override
	public Optional<String> pendingSecret(String enrollmentToken) {
		return Optional.ofNullable(redis.opsForValue().get(pendingKey(enrollmentToken)));
	}

	@Override
	public void deletePendingSecret(String enrollmentToken) {
		redis.delete(pendingKey(enrollmentToken));
	}

	@Override
	public Optional<Long> lastUsedStep(UUID adminId) {
		return Optional.ofNullable(redis.opsForValue().get(RedisKeyPrefixes.ADMIN_TOTP_LAST_STEP + adminId))
			.map(Long::valueOf);
	}

	@Override
	public void recordUsedStep(UUID adminId, long step) {
		redis.opsForValue().set(RedisKeyPrefixes.ADMIN_TOTP_LAST_STEP + adminId, Long.toString(step), USED_STEP_TTL);
	}

	@Override
	public void markSessionRevoked(UUID sessionId) {
		redis.opsForValue()
			.set(RedisKeyPrefixes.ADMIN_REVOKED_SESSION + sessionId, REVOKED, jwtProperties.accessTokenTtl());
	}

	@Override
	public boolean isSessionRevoked(UUID sessionId) {
		return Boolean.TRUE.equals(redis.hasKey(RedisKeyPrefixes.ADMIN_REVOKED_SESSION + sessionId));
	}

	private static String pendingKey(String enrollmentToken) {
		return RedisKeyPrefixes.ADMIN_PENDING_TOTP + TokenService.sha256Hex(enrollmentToken);
	}

}
