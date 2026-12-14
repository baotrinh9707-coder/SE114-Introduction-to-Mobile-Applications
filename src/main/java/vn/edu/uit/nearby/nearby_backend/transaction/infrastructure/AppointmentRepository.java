package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.AppointmentStatus;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

	List<AppointmentStatus> LIVE = List.of(AppointmentStatus.PROPOSED, AppointmentStatus.CONFIRMED);

	@Query("SELECT a.transactionId FROM Appointment a WHERE a.id = :id")
	Optional<UUID> findTransactionIdByAppointmentId(@Param("id") UUID id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT a FROM Appointment a WHERE a.id = :id")
	Optional<Appointment> findLockedById(@Param("id") UUID id);

	@Query("SELECT a FROM Appointment a WHERE a.transactionId = :transactionId AND a.status IN :statuses")
	Optional<Appointment> findByTransactionAndStatus(@Param("transactionId") UUID transactionId,
			@Param("statuses") Collection<AppointmentStatus> statuses);

	/**
	 * The PROPOSED or CONFIRMED appointment of the transaction; there is at most one
	 * (DEC-TX-15).
	 */
	default Optional<Appointment> findLive(UUID transactionId) {
		return findByTransactionAndStatus(transactionId, LIVE);
	}

	List<Appointment> findByTransactionIdOrderByCreatedAtDesc(UUID transactionId);

	/**
	 * UC-SY-06: CONFIRMED meetings that start after {@code now} and no later than
	 * {@code until}, not yet reminded.
	 */
	@Query(value = """
			SELECT id FROM appointments
			WHERE status = 'CONFIRMED' AND reminder_sent_at IS NULL AND meet_at > :now AND meet_at <= :until
			ORDER BY meet_at LIMIT :batch""", nativeQuery = true)
	List<UUID> findIdsReminderDue(@Param("now") Instant now, @Param("until") Instant until, @Param("batch") int batch);

	/**
	 * No-show reports whose contest window has passed.
	 */
	@Query(value = """
			SELECT id FROM appointments
			WHERE status = 'NO_SHOW_REPORTED' AND contest_deadline_at <= :now
			ORDER BY contest_deadline_at LIMIT :batch""", nativeQuery = true)
	List<UUID> findIdsNoShowDue(@Param("now") Instant now, @Param("batch") int batch);

}
