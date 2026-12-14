package vn.edu.uit.nearby.nearby_backend.areaverification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * W05 "lịch sử xác minh khu vực và tín hiệu thiết bị" (FR-MD-09, register MD-W3): the
 * user's latest area verification attempts with their device signals. The exact point is
 * there only until UC-SY-11 purges it (90 days, BR-05); callers must never log it.
 */
public interface VerificationHistory {

	/**
	 * At most this many attempts, newest first.
	 */
	int MAX_ATTEMPTS = 50;

	List<VerificationAttempt> latestOf(UUID userId);

	/**
	 * @param latitude null once purged
	 * @param reasonCodes the rejection reasons of a REJECTED attempt
	 */
	record VerificationAttempt(UUID id, Instant createdAt, String kind, String result, List<String> reasonCodes,
			String gridCell, float accuracyM, @Nullable Float distanceM, boolean mockFlag, boolean mockSuspected,
			@Nullable Double latitude, @Nullable Double longitude, @Nullable Instant locationPurgedAt,
			List<DeviceSignal> signals) {

		public VerificationAttempt {
			reasonCodes = List.copyOf(reasonCodes);
			signals = List.copyOf(signals);
		}

	}

	/**
	 * @param severity HARD or SOFT
	 */
	record DeviceSignal(String code, String severity, @Nullable String rawValue, Instant detectedAt) {

	}

}
