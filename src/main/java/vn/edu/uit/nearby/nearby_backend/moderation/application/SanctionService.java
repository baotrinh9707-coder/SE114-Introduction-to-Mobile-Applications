package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AccountSanctions;
import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.moderation.SanctionIssued;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Appeal;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealWindow;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Sanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.AppealRepository;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.Keyset;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.SanctionRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * UC-AD-04 (FR-MD-05, W05/W06): a moderator warns, suspends for 1, 7 or 30 days, or bans
 * a user, and lifts a sanction. The record is moderation's; identity applies the account
 * effect in the same transaction (plan D1, R8). Every command writes one audit row.
 */
@Service
@Transactional
public class SanctionService {

	static final String SANCTION_TARGET = "SANCTION";

	static final String USER_TARGET = "USER";

	private final SanctionRepository sanctions;

	private final AppealRepository appeals;

	private final AccountSanctions accounts;

	private final AdminAudit audit;

	private final UserSummaries users;

	private final ModerationParameters parameters;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	SanctionService(SanctionRepository sanctions, AppealRepository appeals, AccountSanctions accounts, AdminAudit audit,
			UserSummaries users, ModerationParameters parameters, ApplicationEventPublisher events, Clock clock) {
		this.sanctions = sanctions;
		this.appeals = appeals;
		this.accounts = accounts;
		this.audit = audit;
		this.users = users;
		this.parameters = parameters;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * @param appealDeadline the last instant an appeal is accepted
	 * @param appealStatus the appeal's status, null when none was submitted
	 */
	public record SanctionView(UUID id, UUID userId, SanctionType type, @Nullable Integer durationDays, String reason,
			@Nullable UUID reportId, UUID issuedBy, SanctionStatus status, Instant startsAt, @Nullable Instant endsAt,
			@Nullable Instant liftedAt, @Nullable String liftReason, Instant appealDeadline,
			@Nullable String appealStatus) {

	}

	/**
	 * A row of the W06 sanction list (BG-1): the view plus the sanctioned user's and the
	 * issuer's names, null for an unknown account. Staff only: the user's own view
	 * ({@link SanctionView}) never names the moderator.
	 */
	public record AdminSanctionView(UUID id, UUID userId, @Nullable String userName, SanctionType type,
			@Nullable Integer durationDays, String reason, @Nullable UUID reportId, UUID issuedBy,
			@Nullable String issuedByName, SanctionStatus status, Instant startsAt, @Nullable Instant endsAt,
			@Nullable Instant liftedAt, @Nullable String liftReason, Instant appealDeadline,
			@Nullable String appealStatus) {

		static AdminSanctionView of(SanctionView view, Map<UUID, String> names) {
			return new AdminSanctionView(view.id(), view.userId(), names.get(view.userId()), view.type(),
					view.durationDays(), view.reason(), view.reportId(), view.issuedBy(), names.get(view.issuedBy()),
					view.status(), view.startsAt(), view.endsAt(), view.liftedAt(), view.liftReason(),
					view.appealDeadline(), view.appealStatus());
		}

	}

	/**
	 * UC-AD-04 steps 1–6.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * 403 {@code ADMIN_TARGET_FORBIDDEN} for a staff account or oneself (BR-15)
	 * @throws ConflictException 409 {@code SANCTION_ALREADY_ACTIVE} when the user already
	 * has an ACTIVE suspension or ban (plan R8)
	 */
	public SanctionView issue(NewSanction request) {
		Sanction sanction = issueUnaudited(request);
		audit.record(AuditRecord
			.of(request.issuedBy(), actionOf(sanction.getType()).name(), USER_TARGET, sanction.getUserId())
			.withAfter(afterOf(sanction))
			.withReason(sanction.getReason()));
		return viewOf(sanction);
	}

	/**
	 * UC-AD-04 as the action of a report decision (UC-AD-02 step 7): the report's own
	 * audit row records it, so a decision stays one row (FR-MD-02).
	 */
	Sanction issueUnaudited(NewSanction request) {
		accounts.requireSanctionable(request.userId(), request.issuedBy());
		Sanction sanction = Sanction.issue(request, clock.instant());
		if (sanction.getType().restrictsAccount()) {
			sanctions.findActiveAccountSanction(request.userId()).ifPresent(active -> {
				throw new ConflictException(ErrorCodes.SANCTION_ALREADY_ACTIVE,
						"The user already has an active suspension or ban.",
						Map.of("sanctionId", active.getId().toString()));
			});
		}
		sanctions.saveAndFlush(sanction);
		applyToAccount(sanction);
		events.publishEvent(new SanctionIssued(sanction.getId(), sanction.getUserId(), sanction.getType().name(),
				sanction.getReason(), sanction.getEndsAt(), sanction.getStartsAt()));
		return sanction;
	}

	/**
	 * {@code tab:sm-moderation} "ACTIVE → LIFTED" by a moderator; the account is
	 * restored.
	 * @throws ResourceNotFoundException 404 {@code SANCTION_NOT_FOUND}
	 * @throws ConflictException 409 {@code SANCTION_STATUS_CONFLICT} unless ACTIVE
	 */
	public SanctionView lift(UUID moderatorId, UUID sanctionId, @Nullable String reason) {
		Sanction sanction = sanctions.findLockedById(sanctionId).orElseThrow(SanctionService::notFound);
		sanction.lift(moderatorId, reason, clock.instant());
		restoreAccount(sanction);
		audit.record(
				AuditRecord.of(moderatorId, ModerationAuditAction.SANCTION_LIFTED.name(), SANCTION_TARGET, sanctionId)
					.withBefore(Map.of("status", SanctionStatus.ACTIVE.name()))
					.withAfter(Map.of("status", sanction.getStatus().name()))
					.withReason(sanction.getLiftReason()));
		return viewOf(sanction);
	}

	/**
	 * The account effect of a lifted sanction (moderator lift, accepted appeal).
	 */
	void restoreAccount(Sanction sanction) {
		if (sanction.getType().restrictsAccount()) {
			accounts.restore(sanction.getUserId());
		}
	}

	/**
	 * {@code tab:sm-moderation} "ACTIVE → EXPIRED" for one suspension; identity's own job
	 * reactivates the account (plan R10).
	 * @return whether it expired now
	 */
	boolean expireIfDue(UUID sanctionId, Instant now) {
		return sanctions.findLockedById(sanctionId).map(sanction -> sanction.expireIfDue(now)).orElse(false);
	}

	/**
	 * A36: the user's own sanctions, newest first.
	 */
	@Transactional(readOnly = true)
	public List<SanctionView> mine(UUID userId) {
		return sanctions.findByUserIdOrderByCreatedAtDesc(userId).stream().map(this::viewOf).toList();
	}

	/**
	 * @throws ResourceNotFoundException {@code SANCTION_NOT_FOUND} for another user's
	 * sanction (FR-ID-18)
	 */
	@Transactional(readOnly = true)
	public SanctionView ofUser(UUID userId, UUID sanctionId) {
		Sanction sanction = sanctions.findById(sanctionId).orElseThrow(SanctionService::notFound);
		sanction.requireOwnedBy(userId);
		return viewOf(sanction);
	}

	/**
	 * W06: newest first.
	 */
	@Transactional(readOnly = true)
	public CursorPage<AdminSanctionView> page(@Nullable SanctionStatus status, @Nullable UUID userId,
			@Nullable String cursor, @Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Keyset after = Keyset.newestFirst(Cursor.decode(cursor).orElse(null));
		List<Sanction> fetched = sanctions.findPage(status, userId, after.at(), after.id(),
				PageRequest.ofSize(limit + 1));
		Map<UUID, String> names = users.displayNamesOf(
				fetched.stream().flatMap(sanction -> Stream.of(sanction.getUserId(), sanction.getIssuedBy())).toList());
		return CursorPage.of(fetched, limit, sanction -> new Cursor(sanction.getCreatedAt(), sanction.getId()))
			.map(sanction -> AdminSanctionView.of(viewOf(sanction), names));
	}

	/**
	 * The ACTIVE suspension or ban of a user, for the sign-in answer (plan D4).
	 */
	@Transactional(readOnly = true)
	Optional<Sanction> activeAccountSanctionOf(UUID userId) {
		return sanctions.findActiveAccountSanction(userId);
	}

	AppealWindow appealWindowOf(Sanction sanction) {
		return sanction.appealWindow(parameters.appealRules().window());
	}

	@Transactional(readOnly = true)
	public SanctionView viewOf(Sanction sanction) {
		Optional<Appeal> appeal = appeals.findBySanctionId(sanction.getId());
		Short days = sanction.getDurationDays();
		return new SanctionView(sanction.getId(), sanction.getUserId(), sanction.getType(),
				days == null ? null : days.intValue(), sanction.getReason(), sanction.getReportId(),
				sanction.getIssuedBy(), sanction.getStatus(), sanction.getStartsAt(), sanction.getEndsAt(),
				sanction.getLiftedAt(), sanction.getLiftReason(), appealWindowOf(sanction).closesAt(),
				appeal.map(found -> found.getStatus().name()).orElse(null));
	}

	private void applyToAccount(Sanction sanction) {
		switch (sanction.getType()) {
			case SUSPENSION -> accounts.suspend(sanction.getUserId(), Objects.requireNonNull(sanction.getEndsAt()));
			case PERMANENT_BAN -> accounts.ban(sanction.getUserId());
			case WARNING -> {
			}
		}
	}

	private static ModerationAuditAction actionOf(SanctionType type) {
		return switch (type) {
			case WARNING -> ModerationAuditAction.USER_WARNED;
			case SUSPENSION -> ModerationAuditAction.USER_SUSPENDED;
			case PERMANENT_BAN -> ModerationAuditAction.USER_BANNED;
		};
	}

	private static Map<String, Object> afterOf(Sanction sanction) {
		Map<String, Object> after = new HashMap<>();
		after.put("sanctionId", sanction.getId().toString());
		after.put("type", sanction.getType().name());
		if (sanction.getEndsAt() != null) {
			after.put("endsAt", sanction.getEndsAt().toString());
		}
		if (sanction.getReportId() != null) {
			after.put("reportId", sanction.getReportId().toString());
		}
		return after;
	}

	private static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.SANCTION_NOT_FOUND, "Sanction not found.");
	}

}
