package vn.edu.uit.nearby.nearby_backend.identity.application.port;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Short-lived state of the Admin Console sign-in (FR-AD-01): the TOTP secret shown during
 * enrollment, the last accepted TOTP step of each admin (replay guard, plan R16) and the
 * admin-web sessions revoked before their access token expires.
 */
public interface AdminSignInState {

	void savePendingSecret(String enrollmentToken, String base32Secret, Duration ttl);

	Optional<String> pendingSecret(String enrollmentToken);

	void deletePendingSecret(String enrollmentToken);

	Optional<Long> lastUsedStep(UUID adminId);

	void recordUsedStep(UUID adminId, long step);

	/**
	 * Access tokens of the session stop working at once instead of at their expiry.
	 */
	void markSessionRevoked(UUID sessionId);

	boolean isSessionRevoked(UUID sessionId);

}
