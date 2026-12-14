package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AuditAction;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogFilter;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogStore;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogStore.AuditPosition;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditRow;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.RequestMetadata;

/**
 * The audit log of FR-AD-03 (UC-AD-16, W15): writes in the caller's transaction and the
 * newest-first search.
 */
@Service
public class AdminAuditService implements AdminAudit {

	static final String USER_TARGET = "USER";

	/**
	 * The audit actions that carry a sanction's reason: moderation's (plan D1) and
	 * USER_LOCKED of rows written before identity's own sanction endpoints were retired.
	 */
	private static final Set<String> SANCTIONS = Set.of("USER_SUSPENDED", "USER_BANNED", "USER_LOCKED");

	private final AuditLogStore auditLog;

	private final UserRoleStore userRoles;

	private final UserSummaries users;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public AdminAuditService(AuditLogStore auditLog, UserRoleStore userRoles, UserSummaries users,
			JsonMapper jsonMapper, Clock clock) {
		this.auditLog = auditLog;
		this.userRoles = userRoles;
		this.users = users;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void record(AuditRecord record) {
		Optional<RequestMetadata> request = RequestMetadata.current();
		auditLog.append(new AuditRow(null, clock.instant().truncatedTo(ChronoUnit.MILLIS), record.actorId(),
				rolesOf(record.actorId()), record.action(), record.targetType(), record.targetId(),
				json(record.before()), json(record.after()), record.reason(),
				request.map(RequestMetadata::ip).orElse(null), request.map(RequestMetadata::userAgent).orElse(null),
				request.map(RequestMetadata::requestId).orElse(null)));
	}

	/**
	 * Newest first (UC-AD-16).
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException
	 * {@code INVALID_CURSOR}
	 */
	@Transactional(readOnly = true)
	public CursorPage<AuditEntryView> search(AuditLogFilter filter, @Nullable String cursor,
			@Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		AuditPosition after = AuditCursor.decode(cursor).orElse(null);
		List<AuditRow> fetched = auditLog.page(filter, after, limit + 1);
		Map<UUID, String> actorNames = users.displayNamesOf(fetched.stream().map(AuditRow::actorId).toList());
		List<AuditEntryView> rows = fetched.stream().map(row -> view(row, actorNames)).toList();
		return AuditCursor.page(rows, limit);
	}

	/**
	 * @return the reason an admin gave for the latest suspension or ban of the user
	 */
	@Transactional(readOnly = true)
	public Optional<String> latestSanctionReason(UUID userId) {
		return auditLog.latestReason(USER_TARGET, userId.toString(), SANCTIONS);
	}

	private @Nullable String rolesOf(@Nullable UUID actorId) {
		if (actorId == null) {
			return null;
		}
		Set<AdminRole> roles = userRoles.rolesOf(actorId);
		return roles.isEmpty() ? null : roles.stream().map(AdminRole::name).sorted().collect(Collectors.joining(","));
	}

	private @Nullable String json(@Nullable Map<String, ?> values) {
		return values == null ? null : jsonMapper.writeValueAsString(values);
	}

	@SuppressWarnings("unchecked")
	private @Nullable Map<String, Object> map(@Nullable String json) {
		return json == null ? null : jsonMapper.readValue(json, Map.class);
	}

	private AuditEntryView view(AuditRow row, Map<UUID, String> actorNames) {
		UUID actorId = row.actorId();
		return new AuditEntryView(row.id(), row.createdAt(), actorId, actorId == null ? null : actorNames.get(actorId),
				row.actorRoles(), row.action(), row.targetType(), row.targetId(), map(row.before()), map(row.after()),
				row.reason(), row.ip(), row.userAgent(), row.requestId());
	}

}
