package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.moderation.AppealDecided;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Appeal;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Appeal.AppealDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealRules;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealRules.AppealRequest;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Sanction;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.AppealRepository;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.Keyset;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.SanctionRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * UC-SP-04 (FR-MD-06, A36): a sanctioned user appeals once inside
 * {@code appeal.window_days}; UC-AD-05 (W06): another moderator upholds or lifts the
 * sanction (plan R9, R23).
 */
@Service
@Transactional
public class AppealService {

	private static final String APPEAL_TARGET = "APPEAL";

	private static final String STATUS = "status";

	private final AppealRepository appeals;

	private final SanctionRepository sanctions;

	private final SanctionService sanctionService;

	private final UserSummaries users;

	private final ModerationParameters parameters;

	private final AdminAudit audit;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	AppealService(AppealRepository appeals, SanctionRepository sanctions, SanctionService sanctionService,
			UserSummaries users, ModerationParameters parameters, AdminAudit audit, ApplicationEventPublisher events,
			Clock clock) {
		this.appeals = appeals;
		this.sanctions = sanctions;
		this.sanctionService = sanctionService;
		this.users = users;
		this.parameters = parameters;
		this.audit = audit;
		this.events = events;
		this.clock = clock;
	}

	public record AppealView(UUID id, UUID sanctionId, UUID userId, @Nullable String userName, String statement,
			AppealStatus status, @Nullable UUID reviewedBy, @Nullable String decisionNote, Instant createdAt,
			@Nullable Instant decidedAt, long version) {

	}

	/**
	 * A row of W06 with the sanction it is about.
	 */
	public record AppealDetail(AppealView appeal, SanctionService.SanctionView sanction) {

	}

	/**
	 * UC-SP-04 steps 1–5.
	 * @throws ResourceNotFoundException 404 {@code SANCTION_NOT_FOUND} for another user's
	 * sanction
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException 409
	 * {@code APPEAL_EXISTS}, {@code APPEAL_WINDOW_CLOSED},
	 * {@code SANCTION_STATUS_CONFLICT}
	 */
	public AppealView submit(UUID userId, UUID sanctionId, @Nullable String statement) {
		Sanction sanction = sanctions.findLockedById(sanctionId).orElseThrow(AppealService::sanctionNotFound);
		sanction.requireOwnedBy(userId);
		AppealRules rules = parameters.appealRules();
		rules.requireNoEarlierAppeal(appeals.findBySanctionId(sanctionId));
		Appeal appeal = rules.submit(sanction, new AppealRequest(userId, statement == null ? "" : statement),
				clock.instant());
		return viewOf(appeals.saveAndFlush(appeal));
	}

	/**
	 * W06 queue, oldest first.
	 */
	@Transactional(readOnly = true)
	public CursorPage<AppealView> page(@Nullable AppealStatus status, @Nullable String cursor,
			@Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Keyset after = Keyset.oldestFirst(Cursor.decode(cursor).orElse(null));
		List<Appeal> fetched = appeals.findPage(status, after.at(), after.id(), PageRequest.ofSize(limit + 1));
		Map<UUID, String> names = users.displayNamesOf(fetched.stream().map(Appeal::getUserId).toList());
		return CursorPage.of(fetched, limit, appeal -> new Cursor(appeal.getCreatedAt(), appeal.getId()))
			.map(appeal -> viewOf(appeal, names));
	}

	@Transactional(readOnly = true)
	public AppealDetail detail(UUID appealId) {
		Appeal appeal = appeals.findById(appealId).orElseThrow(AppealService::notFound);
		Sanction sanction = sanctions.findById(appeal.getSanctionId()).orElseThrow(AppealService::sanctionNotFound);
		return new AppealDetail(viewOf(appeal), sanctionService.viewOf(sanction));
	}

	/**
	 * UC-AD-05 step 2: SUBMITTED → IN_REVIEW.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * 403 {@code SAME_OPERATOR_FORBIDDEN} for the sanction's issuer
	 */
	public AppealDetail claim(UUID moderatorId, UUID appealId, long version) {
		Appeal appeal = locked(appealId, version);
		Sanction sanction = sanctions.findLockedById(appeal.getSanctionId())
			.orElseThrow(AppealService::sanctionNotFound);
		appeal.claim(moderatorId, sanction, clock.instant());
		audit.record(AuditRecord.of(moderatorId, ModerationAuditAction.APPEAL_CLAIMED.name(), APPEAL_TARGET, appealId)
			.withBefore(Map.of(STATUS, AppealStatus.SUBMITTED.name()))
			.withAfter(Map.of(STATUS, appeal.getStatus().name())));
		appeals.saveAndFlush(appeal);
		return new AppealDetail(viewOf(appeal), sanctionService.viewOf(sanction));
	}

	/**
	 * UC-AD-05 steps 3–6: SANCTION_LIFTED lifts the sanction and restores the account.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * 422 {@code REASON_REQUIRED}
	 */
	public AppealDetail decide(UUID moderatorId, UUID appealId, long version, AppealOutcome outcome,
			@Nullable String note) {
		Appeal appeal = locked(appealId, version);
		Sanction sanction = sanctions.findLockedById(appeal.getSanctionId())
			.orElseThrow(AppealService::sanctionNotFound);
		Instant now = clock.instant();
		appeal.decide(new AppealDecision(moderatorId, outcome, note), sanction, now);
		if (outcome == AppealOutcome.SANCTION_LIFTED) {
			sanctionService.restoreAccount(sanction);
		}
		sanctions.saveAndFlush(sanction);
		appeals.saveAndFlush(appeal);
		audit.record(AuditRecord.of(moderatorId, ModerationAuditAction.APPEAL_DECIDED.name(), APPEAL_TARGET, appealId)
			.withBefore(Map.of(STATUS, AppealStatus.IN_REVIEW.name()))
			.withAfter(Map.of(STATUS, appeal.getStatus().name(), "sanctionStatus", sanction.getStatus().name()))
			.withReason(appeal.getDecisionNote()));
		events.publishEvent(new AppealDecided(appeal.getId(), sanction.getId(), appeal.getUserId(), outcome.name(),
				String.valueOf(appeal.getDecisionNote()), now));
		return new AppealDetail(viewOf(appeal), sanctionService.viewOf(sanction));
	}

	private Appeal locked(UUID appealId, long version) {
		Appeal appeal = appeals.findLockedById(appealId).orElseThrow(AppealService::notFound);
		appeal.requireVersion(version);
		return appeal;
	}

	private AppealView viewOf(Appeal appeal) {
		return viewOf(appeal, users.displayNamesOf(List.of(appeal.getUserId())));
	}

	/**
	 * BG-1: the appellant's name for W06; for the user's own answer it is their own name.
	 */
	private static AppealView viewOf(Appeal appeal, Map<UUID, String> names) {
		return new AppealView(appeal.getId(), appeal.getSanctionId(), appeal.getUserId(), names.get(appeal.getUserId()),
				appeal.getStatement(), appeal.getStatus(), appeal.getReviewedBy(), appeal.getDecisionNote(),
				appeal.getCreatedAt(), appeal.getDecidedAt(), appeal.getVersion());
	}

	private static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.APPEAL_NOT_FOUND, "Appeal not found.");
	}

	private static ResourceNotFoundException sanctionNotFound() {
		return new ResourceNotFoundException(ErrorCodes.SANCTION_NOT_FOUND, "Sanction not found.");
	}

}
