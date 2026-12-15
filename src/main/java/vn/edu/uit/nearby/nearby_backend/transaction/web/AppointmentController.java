package vn.edu.uit.nearby.nearby_backend.transaction.web;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.idempotency.Idempotent;
import vn.edu.uit.nearby.nearby_backend.transaction.application.AppointmentService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.AppointmentService.CheckInNonce;
import vn.edu.uit.nearby.nearby_backend.transaction.application.AppointmentService.CheckInProgress;
import vn.edu.uit.nearby.nearby_backend.transaction.application.AppointmentService.CheckInReceipt;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionQueries.AppointmentView;

/**
 * Answers to a meeting proposal and the no-show report (FR-TX-07, FR-TX-11, A19, A22).
 * Only the two parties of the transaction see an appointment; anyone else gets 404.
 */
@Tag(name = "Appointments", description = "Confirm, decline, reschedule, cancel a meeting; no-show (FR-TX-07, 11)")
@RestController
@RequestMapping(ApiPaths.APPOINTMENTS_BASE)
public class AppointmentController {

	private static final String NOT_FOUND = "APPOINTMENT_NOT_FOUND: unknown or not the caller's";

	private final AppointmentService appointments;

	public AppointmentController(AppointmentService appointments) {
		this.appointments = appointments;
	}

	@Operation(operationId = "confirmAppointment", summary = "Confirm the other party's proposal (FR-TX-07)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/confirm")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: the proposer cannot confirm")
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409", description = "INVALID_APPOINTMENT_STATE | TRANSACTION_NOT_ACCEPTED")
	public AppointmentView confirm(@PathVariable UUID appointmentId) {
		return AppointmentView.of(appointments.confirm(CurrentUser.requireId(), appointmentId));
	}

	@Operation(operationId = "declineAppointment", summary = "Decline the other party's proposal (FR-TX-07)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/decline")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: the proposer cannot decline")
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409", description = "INVALID_APPOINTMENT_STATE")
	public AppointmentView decline(@PathVariable UUID appointmentId) {
		return AppointmentView.of(appointments.decline(CurrentUser.requireId(), appointmentId));
	}

	@Operation(operationId = "rescheduleAppointment",
			summary = "Replace a PROPOSED or CONFIRMED meeting with a new time and place (FR-TX-07)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/reschedule")
	@ApiResponse(responseCode = "201", description = "The new PROPOSED appointment; the old one is SUPERSEDED")
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED")
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409",
			description = "INVALID_APPOINTMENT_STATE: only a PROPOSED or CONFIRMED one (C-15) | TRANSACTION_NOT_ACCEPTED")
	public ResponseEntity<AppointmentView> reschedule(@PathVariable UUID appointmentId,
			@Valid @RequestBody TradeRequests.Meeting request) {
		AppointmentView replacement = AppointmentView
			.of(appointments.reschedule(CurrentUser.requireId(), appointmentId, request.toPlan()));
		return ResponseEntity.status(HttpStatus.CREATED).body(replacement);
	}

	@Operation(operationId = "cancelAppointment", summary = "Cancel a PROPOSED or CONFIRMED meeting (FR-TX-07)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/cancel")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409", description = "INVALID_APPOINTMENT_STATE")
	public AppointmentView cancel(@PathVariable UUID appointmentId) {
		return AppointmentView.of(appointments.cancel(CurrentUser.requireId(), appointmentId));
	}

	@Operation(operationId = "reportNoShow",
			summary = "Report the other party absent, from 30 minutes after a confirmed meeting (UC-TX-10)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/report-no-show")
	@ApiResponse(responseCode = "200",
			description = "NO_SHOW_REPORTED; the other party may contest until contestDeadlineAt by opening a "
					+ "NO_SHOW dispute (POST /disputes, moderation plan D5)")
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409",
			description = "INVALID_APPOINTMENT_STATE: not CONFIRMED, or before the 30-minute "
					+ "grace period (reportableFrom)")
	public AppointmentView reportNoShow(@PathVariable UUID appointmentId) {
		return AppointmentView.of(appointments.reportNoShow(CurrentUser.requireId(), appointmentId));
	}

	@Operation(operationId = "issueAppointmentCheckInNonce", summary = "Get a one-time GPS check-in nonce (W09-A)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/check-ins/nonce")
	@ApiResponse(responseCode = "200", description = "Nonce and its expiration", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "LOCATION_CONSENT_REQUIRED")
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409",
			description = "CHECK_IN_WINDOW_CLOSED | INVALID_APPOINTMENT_STATE | TRANSACTION_NOT_ACCEPTED")
	public CheckInNonce issueCheckInNonce(@PathVariable UUID appointmentId) {
		return appointments.issueCheckInNonce(CurrentUser.requireId(), appointmentId);
	}

	@Operation(operationId = "recordAppointmentCheckIn", summary = "Record the caller's GPS fix (W09-A)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = TransactionController.IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/{appointmentId}/check-ins")
	@ApiResponse(responseCode = "200", description = "Check-in receipt without coordinates", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED")
	@ApiResponse(responseCode = "403", description = "LOCATION_CONSENT_REQUIRED")
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409",
			description = "CHECK_IN_NONCE_INVALID | CHECK_IN_WINDOW_CLOSED "
					+ "| INVALID_APPOINTMENT_STATE | TRANSACTION_NOT_ACCEPTED")
	@ApiResponse(responseCode = "422", description = "CHECK_IN_FIX_STALE")
	public CheckInReceipt checkIn(@PathVariable UUID appointmentId, @Valid @RequestBody TradeRequests.CheckIn request) {
		TradeRequests.Point point = request.point();
		return appointments.checkIn(CurrentUser.requireId(), appointmentId, request.nonce(),
				new GeoPoint(point.latitude(), point.longitude()), request.accuracyMeters(), request.fixTime());
	}

	@Operation(operationId = "getAppointmentCheckInStatus",
			summary = "Check whether both parties checked in near the meeting point (W10-A)")
	@GetMapping("/{appointmentId}/check-ins/status")
	@ApiResponse(responseCode = "200", description = "Check-in status without GPS coordinates or distances",
			useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = NOT_FOUND)
	@ApiResponse(responseCode = "409", description = "INVALID_APPOINTMENT_STATE | TRANSACTION_NOT_ACCEPTED")
	public CheckInProgress checkInStatus(@PathVariable UUID appointmentId) {
		return appointments.checkInProgress(CurrentUser.requireId(), appointmentId);
	}

}
