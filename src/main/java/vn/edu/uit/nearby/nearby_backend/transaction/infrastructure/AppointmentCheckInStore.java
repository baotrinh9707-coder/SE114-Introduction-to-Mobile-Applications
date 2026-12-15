package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;

@Repository
public class AppointmentCheckInStore {

	private final JdbcClient jdbc;

	AppointmentCheckInStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void issueNonce(UUID appointmentId, UUID userId, UUID nonce, Instant expiresAt) {
		jdbc.sql("""
				INSERT INTO appointment_check_in_nonces (appointment_id, user_id, nonce, expires_at)
				VALUES (:appointment, :user, :nonce, :expires)
				ON CONFLICT (appointment_id, user_id)
				DO UPDATE SET nonce = EXCLUDED.nonce, expires_at = EXCLUDED.expires_at
				""")
			.param("appointment", appointmentId)
			.param("user", userId)
			.param("nonce", nonce)
			.param("expires", utc(expiresAt))
			.update();
	}

	public boolean consumeNonce(UUID appointmentId, UUID userId, UUID nonce, Instant now) {
		return jdbc.sql("""
				DELETE FROM appointment_check_in_nonces
				WHERE appointment_id = :appointment AND user_id = :user AND nonce = :nonce AND expires_at > :now
				""")
			.param("appointment", appointmentId)
			.param("user", userId)
			.param("nonce", nonce)
			.param("now", utc(now))
			.update() == 1;
	}

	public boolean saveFix(UUID appointmentId, UUID userId, GeoPoint point, double accuracy, Instant fixAt,
			Instant now) {
		return jdbc.sql("""
				INSERT INTO appointment_check_ins
				    (appointment_id, user_id, location, accuracy_meters, fix_at, recorded_at)
				VALUES (:appointment, :user, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography,
				        :accuracy, :fixAt, :now)
				ON CONFLICT (appointment_id, user_id) DO UPDATE
					SET location = EXCLUDED.location, accuracy_meters = EXCLUDED.accuracy_meters,
					    fix_at = EXCLUDED.fix_at, recorded_at = EXCLUDED.recorded_at
				WHERE appointment_check_ins.fix_at < EXCLUDED.fix_at
				""")
			.param("appointment", appointmentId)
			.param("user", userId)
			.param("lon", point.longitude())
			.param("lat", point.latitude())
			.param("accuracy", accuracy)
			.param("fixAt", utc(fixAt))
			.param("now", utc(now))
			.update() == 1;
	}

	/**
	 * V24 stores one latest accepted fix per person and meeting. Compare the three
	 * distances in PostGIS so only the result leaves this query.
	 */
	public Optional<Boolean> areBothNearMeeting(UUID appointmentId, UUID firstUser, UUID secondUser, Instant opensAt,
			Instant closesAt, int radiusMeters) {
		return jdbc.sql("""
				SELECT ST_DWithin(first_fix.location, meeting.place_location, :radius)
				   AND ST_DWithin(second_fix.location, meeting.place_location, :radius)
				   AND ST_DWithin(first_fix.location, second_fix.location, :radius)
				FROM appointments meeting
				JOIN appointment_check_ins first_fix
				  ON first_fix.appointment_id = meeting.id AND first_fix.user_id = :firstUser
				JOIN appointment_check_ins second_fix
				  ON second_fix.appointment_id = meeting.id AND second_fix.user_id = :secondUser
				WHERE meeting.id = :appointment
				  AND first_fix.fix_at >= :opensAt AND first_fix.fix_at < :closesAt
				  AND second_fix.fix_at >= :opensAt AND second_fix.fix_at < :closesAt
				  AND first_fix.recorded_at >= :opensAt AND first_fix.recorded_at < :closesAt
				  AND second_fix.recorded_at >= :opensAt AND second_fix.recorded_at < :closesAt
				""")
			.param("appointment", appointmentId)
			.param("firstUser", firstUser)
			.param("secondUser", secondUser)
			.param("opensAt", utc(opensAt))
			.param("closesAt", utc(closesAt))
			.param("radius", radiusMeters)
			.query(Boolean.class)
			.optional();
	}

	public void deleteExpired(Instant now, Instant fixCutoff) {
		jdbc.sql("DELETE FROM appointment_check_in_nonces WHERE expires_at <= :now").param("now", utc(now)).update();
		jdbc.sql("DELETE FROM appointment_check_ins WHERE recorded_at <= :cutoff")
			.param("cutoff", utc(fixCutoff))
			.update();
	}

	public void deleteForUser(UUID userId) {
		jdbc.sql("DELETE FROM appointment_check_in_nonces WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM appointment_check_ins WHERE user_id = :id").param("id", userId).update();
	}

	private static OffsetDateTime utc(Instant time) {
		return time.atOffset(ZoneOffset.UTC);
	}

}
