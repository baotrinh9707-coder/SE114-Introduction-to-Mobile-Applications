package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.UserSessions;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AuditAction;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.RevokeReason;
import vn.edu.uit.nearby.nearby_backend.identity.domain.StaffRoles;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.UserRole;
import vn.edu.uit.nearby.nearby_backend.identity.domain.password.PasswordPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermission;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

/**
 * Admin accounts and roles on W16 (UC-AD-17, FR-AD-02): only SUPER_ADMIN (permission
 * STAFF_MANAGE) gets here. Every command writes one audit row; a role change, a disable
 * and a TOTP reset end the account's admin-web sessions (plan R17); the last active
 * SUPER_ADMIN is kept (409 {@code LAST_SUPER_ADMIN}).
 */
@Service
public class StaffAccountService {

	static final String STAFF_TARGET = "STAFF";

	private static final String ROLES = "roles";

	private static final String STATUS = "status";

	private final UserRepository users;

	private final UserRoleStore userRoles;

	private final PasswordPolicy passwordPolicy;

	private final PasswordEncoder passwordEncoder;

	private final AdminSessions adminSessions;

	private final UserSessions userSessions;

	private final AdminAudit audit;

	private final Clock clock;

	public StaffAccountService(UserRepository users, UserRoleStore userRoles, PasswordPolicy passwordPolicy,
			PasswordEncoder passwordEncoder, AdminSessions adminSessions, UserSessions userSessions, AdminAudit audit,
			Clock clock) {
		this.users = users;
		this.userRoles = userRoles;
		this.passwordPolicy = passwordPolicy;
		this.passwordEncoder = passwordEncoder;
		this.adminSessions = adminSessions;
		this.userSessions = userSessions;
		this.audit = audit;
		this.clock = clock;
	}

	/**
	 * Every admin account, oldest first.
	 */
	@Transactional(readOnly = true)
	public List<StaffView> list() {
		List<User> staff = users.findByRoleOrderByCreatedAtAsc(UserRole.ADMIN);
		Map<UUID, Set<AdminRole>> roles = userRoles.rolesOf(staff.stream().map(User::getId).toList());
		return staff.stream().map(user -> StaffView.of(user, roles.getOrDefault(user.getId(), Set.of()))).toList();
	}

	/**
	 * UI-G2 (UC-AD-02 A3, UC-AD-06 step 2): the active staff a report or dispute can be
	 * assigned to, that is whose roles grant both {@code REPORTS_MANAGE} and
	 * {@code DISPUTES_DECIDE} (MODERATOR, SUPER_ADMIN), by name. Id and name only, so a
	 * moderator learns nothing else about other staff.
	 */
	@Transactional(readOnly = true)
	public List<StaffAssignee> assignees() {
		List<User> staff = users.findByRoleOrderByCreatedAtAsc(UserRole.ADMIN)
			.stream()
			.filter(user -> user.getStatus() == AccountStatus.ACTIVE)
			.toList();
		Map<UUID, Set<AdminRole>> roles = userRoles.rolesOf(staff.stream().map(User::getId).toList());
		return staff.stream()
			.filter(user -> canBeAssigned(roles.getOrDefault(user.getId(), Set.of())))
			.map(user -> new StaffAssignee(user.getId(), user.getDisplayName()))
			.sorted(Comparator.comparing(StaffAssignee::displayName, String.CASE_INSENSITIVE_ORDER)
				.thenComparing(StaffAssignee::id))
			.toList();
	}

	private static boolean canBeAssigned(Set<AdminRole> roles) {
		Set<AdminPermission> granted = AdminRole.permissionsOf(roles);
		return granted.contains(AdminPermission.REPORTS_MANAGE) && granted.contains(AdminPermission.DISPUTES_DECIDE);
	}

	/**
	 * One entry of the reassign dialog (UI-G2).
	 */
	public record StaffAssignee(UUID id, String displayName) {
	}

	/**
	 * Creates an admin account with a temporary password; it must enrol TOTP and choose
	 * its own password at the first login (tab:sr-ad, plan D15).
	 * @throws ConflictException {@code EMAIL_UNAVAILABLE}
	 * @throws vn.edu.uit.nearby.nearby_backend.identity.domain.password.WeakPasswordException
	 */
	@Transactional
	public StaffView create(CreateStaffCommand command) {
		EmailAddress email = EmailAddress.of(command.email());
		StaffRoles roles = new StaffRoles(command.roles());
		if (users.existsByEmail(email.value())) {
			throw new ConflictException(ErrorCodes.EMAIL_UNAVAILABLE, "This email address cannot be used.");
		}
		passwordPolicy.validate(command.temporaryPassword(), email);
		Instant now = clock.instant();
		User staff = users.saveAndFlush(User.administrator(email, passwordEncoder.encode(command.temporaryPassword()),
				command.displayName(), now));
		userRoles.replace(staff.getId(), roles.roles(), command.actorId(), now);
		audit.record(AuditRecord.of(command.actorId(), AuditAction.STAFF_CREATED.name(), STAFF_TARGET, staff.getId())
			.withAfter(Map.of("email", email.value(), ROLES, names(roles.roles()))));
		return StaffView.of(staff, roles.roles());
	}

	/**
	 * @throws ResourceNotFoundException {@code STAFF_NOT_FOUND}
	 * @throws ConflictException {@code LAST_SUPER_ADMIN}
	 */
	@Transactional
	public StaffView changeRoles(UUID actorId, UUID staffId, Set<AdminRole> requested) {
		StaffRoles roles = new StaffRoles(requested);
		User staff = requireStaff(staffId);
		Set<AdminRole> before = userRoles.rolesOf(staffId);
		boolean staysActiveSuperAdmin = roles.isSuperAdmin() && staff.getStatus() == AccountStatus.ACTIVE;
		StaffRoles.ensureSuperAdminRemains(before, staysActiveSuperAdmin, userRoles.countActiveSuperAdmins());
		userRoles.replace(staffId, roles.roles(), actorId, clock.instant());
		adminSessions.endAll(staffId, RevokeReason.ADMIN);
		audit.record(AuditRecord.of(actorId, AuditAction.STAFF_ROLES_CHANGED.name(), STAFF_TARGET, staffId)
			.withBefore(Map.of(ROLES, names(before)))
			.withAfter(Map.of(ROLES, names(roles.roles()))));
		return StaffView.of(staff, roles.roles());
	}

	/**
	 * The account can no longer sign in; its sessions end.
	 * @throws ConflictException {@code STAFF_STATUS_CONFLICT} unless ACTIVE,
	 * {@code LAST_SUPER_ADMIN}
	 */
	@Transactional
	public StaffView disable(UUID actorId, UUID staffId, String reason) {
		User staff = requireStaff(staffId);
		if (staff.getStatus() != AccountStatus.ACTIVE) {
			throw new ConflictException(ErrorCodes.STAFF_STATUS_CONFLICT, "Only an active account can be disabled.");
		}
		Set<AdminRole> roles = userRoles.rolesOf(staffId);
		StaffRoles.ensureSuperAdminRemains(roles, false, userRoles.countActiveSuperAdmins());
		staff.ban(clock.instant());
		adminSessions.endAll(staffId, RevokeReason.ADMIN);
		userSessions.endAll(staffId, RevokeReason.ADMIN);
		audit.record(AuditRecord.of(actorId, AuditAction.STAFF_DISABLED.name(), STAFF_TARGET, staffId)
			.withBefore(Map.of(STATUS, AccountStatus.ACTIVE))
			.withAfter(Map.of(STATUS, staff.getStatus()))
			.withReason(reason));
		return StaffView.of(staff, roles);
	}

	/**
	 * The next login must enrol a new authenticator, for a lost phone or a lost
	 * {@code ADMIN_TOTP_AES_KEY}.
	 * @throws ResourceNotFoundException {@code STAFF_NOT_FOUND}
	 */
	@Transactional
	public StaffView resetTotp(UUID actorId, UUID staffId, @Nullable String reason) {
		User staff = requireStaff(staffId);
		boolean hadTotp = staff.hasTotp();
		staff.resetTotp(clock.instant());
		adminSessions.endAll(staffId, RevokeReason.ADMIN);
		audit.record(AuditRecord.of(actorId, AuditAction.STAFF_TOTP_RESET.name(), STAFF_TARGET, staffId)
			.withBefore(Map.of("totpEnrolled", hadTotp))
			.withAfter(Map.of("totpEnrolled", false))
			.withReason(reason));
		return StaffView.of(staff, userRoles.rolesOf(staffId));
	}

	private User requireStaff(UUID staffId) {
		return users.findById(staffId)
			.filter(User::isAdmin)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.STAFF_NOT_FOUND, "Admin account not found."));
	}

	private static List<String> names(Set<AdminRole> roles) {
		return roles.stream().map(AdminRole::name).sorted().toList();
	}

	public record CreateStaffCommand(UUID actorId, String email, String displayName, String temporaryPassword,
			Set<AdminRole> roles) {

	}

}
