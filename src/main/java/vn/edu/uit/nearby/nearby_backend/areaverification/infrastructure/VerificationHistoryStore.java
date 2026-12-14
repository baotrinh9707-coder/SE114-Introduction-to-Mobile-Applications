package vn.edu.uit.nearby.nearby_backend.areaverification.infrastructure;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.areaverification.VerificationHistory;

/**
 * Reads {@code area_verifications} and {@code device_signals} for User 360 (FR-MD-09).
 */
@Repository
class VerificationHistoryStore implements VerificationHistory {

	private final JdbcClient jdbc;

	VerificationHistoryStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	@Transactional(readOnly = true)
	public List<VerificationAttempt> latestOf(UUID userId) {
		Map<UUID, List<DeviceSignal>> signals = jdbc.sql("""
				SELECT s.area_verification_id, s.signal_code, s.severity, s.raw_value, s.detected_at
				FROM device_signals s
				WHERE s.area_verification_id IN (
				    SELECT id FROM area_verifications WHERE user_id = :user ORDER BY created_at DESC LIMIT :limit)
				ORDER BY s.detected_at, s.id
				""")
			.param("user", userId)
			.param("limit", MAX_ATTEMPTS)
			.query((rs, row) -> Map.entry(rs.getObject("area_verification_id", UUID.class),
					new DeviceSignal(rs.getString("signal_code"), rs.getString("severity"), rs.getString("raw_value"),
							rs.getTimestamp("detected_at").toInstant())))
			.list()
			.stream()
			.collect(Collectors.groupingBy(Map.Entry::getKey,
					Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
		return jdbc.sql("""
				SELECT id, created_at, kind, result, reason_codes, grid_cell, accuracy_m, distance_m, mock_flag,
				       is_mock_suspected, ST_Y(reported_location::geometry) AS lat,
				       ST_X(reported_location::geometry) AS lon, location_purged_at
				FROM area_verifications WHERE user_id = :user ORDER BY created_at DESC LIMIT :limit
				""")
			.param("user", userId)
			.param("limit", MAX_ATTEMPTS)
			.query((rs, row) -> attemptOf(rs, signals))
			.list();
	}

	private static VerificationAttempt attemptOf(ResultSet rs, Map<UUID, List<DeviceSignal>> signals)
			throws SQLException {
		UUID id = rs.getObject("id", UUID.class);
		Array codes = rs.getArray("reason_codes");
		float distance = rs.getFloat("distance_m");
		Float distanceM = rs.wasNull() ? null : distance;
		double lat = rs.getDouble("lat");
		Double latitude = rs.wasNull() ? null : lat;
		double lon = rs.getDouble("lon");
		Double longitude = rs.wasNull() ? null : lon;
		Timestamp purged = rs.getTimestamp("location_purged_at");
		return new VerificationAttempt(id, rs.getTimestamp("created_at").toInstant(), rs.getString("kind"),
				rs.getString("result"), codes == null ? List.of() : Arrays.asList((String[]) codes.getArray()),
				rs.getString("grid_cell"), rs.getFloat("accuracy_m"), distanceM, rs.getBoolean("mock_flag"),
				rs.getBoolean("is_mock_suspected"), latitude, longitude, purged == null ? null : purged.toInstant(),
				signals.getOrDefault(id, List.of()));
	}

}
