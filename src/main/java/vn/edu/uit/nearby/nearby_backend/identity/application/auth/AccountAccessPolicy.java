package vn.edu.uit.nearby.nearby_backend.identity.application.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AccountDeletionCancelled;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails.ActiveSanction;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionLifted;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminAuditService;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.domain.LoginReactivation;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService.AccessToken;

/**
 * Decides whether an authenticated account may get tokens (FR-ID-19). A sanctioned
 * account is told why, until when and how to appeal (moderation plan D4) instead of the
 * generic login error.
 */
@Component
public class AccountAccessPolicy {

	private final AdminAuditService auditLog;

	private final List<SanctionDetails> sanctionDetails;

	private final TokenService tokens;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	public AccountAccessPolicy(AdminAuditService auditLog, List<SanctionDetails> sanctionDetails, TokenService tokens,
			ApplicationEventPublisher events, Clock clock) {
		this.auditLog = auditLog;
		this.sanctionDetails = List.copyOf(sanctionDetails);
		this.tokens = tokens;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * Ends an expired suspension or a pending deletion, then rejects a sanctioned
	 * account.
	 * @throws OperationNotAllowedException {@code ACCOUNT_SUSPENDED} or
	 * {@code ACCOUNT_BANNED}
	 */
	public void admitLogin(User user) {
		Instant now = clock.instant();
		user.reactivateOnLogin(now).ifPresent(reactivation -> publish(user, reactivation, now));
		ensureNotSanctioned(user);
	}

	public void ensureNotSanctioned(User user) {
		if (!user.isSanctioned()) {
			return;
		}
		Map<String, Object> details = new HashMap<>();
		Optional<ActiveSanction> active = activeSanctionOf(user);
		active.ifPresentOrElse(sanction -> describe(user, sanction, details),
				() -> auditLog.latestSanctionReason(user.getId()).ifPresent(reason -> details.put("reason", reason)));
		if (user.getStatus() == AccountStatus.SUSPENDED) {
			details.put("suspendedUntil", user.getSuspendedUntil());
			throw new OperationNotAllowedException(ErrorCodes.ACCOUNT_SUSPENDED, "This account is suspended.", details);
		}
		throw new OperationNotAllowedException(ErrorCodes.ACCOUNT_BANNED, "This account is banned.", details);
	}

	/**
	 * Plan D4: while the appeal window is open the answer carries a 30-minute appeal
	 * token for {@code GET /sanctions/{id}} and {@code POST /sanctions/{id}/appeal}.
	 */
	private void describe(User user, ActiveSanction sanction, Map<String, Object> details) {
		details.put("reason", sanction.reason());
		details.put("sanctionId", sanction.sanctionId());
		Instant deadline = sanction.appealDeadline();
		if (deadline == null) {
			return;
		}
		details.put("appealDeadline", deadline);
		if (clock.instant().isBefore(deadline)) {
			AccessToken appealToken = tokens.issueAppealToken(user.getId(), sanction.sanctionId());
			details.put("appealToken", appealToken.value());
			details.put("appealTokenExpiresAt", appealToken.expiresAt());
		}
	}

	private Optional<ActiveSanction> activeSanctionOf(User user) {
		return sanctionDetails.stream()
			.map(source -> source.activeAccountSanctionOf(user.getId()))
			.flatMap(Optional::stream)
			.findFirst();
	}

	private void publish(User user, LoginReactivation reactivation, Instant now) {
		events.publishEvent(switch (reactivation) {
			case SUSPENSION_ENDED -> new SanctionLifted(user.getId(), now);
			case DELETION_CANCELLED -> new AccountDeletionCancelled(user.getId(), now);
		});
	}

}
