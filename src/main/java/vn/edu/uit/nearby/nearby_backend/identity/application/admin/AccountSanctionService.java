package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AccountSanctions;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionLifted;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionType;
import vn.edu.uit.nearby.nearby_backend.identity.UserSanctioned;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.UserSessions;
import vn.edu.uit.nearby.nearby_backend.identity.domain.RevokeReason;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;

/**
 * Applies moderation sanctions to accounts (moderation plan D1). The audit row is written
 * by moderation, which knows the decision.
 */
@Service
class AccountSanctionService implements AccountSanctions {

	private final UserRepository users;

	private final UserSessions sessions;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	AccountSanctionService(UserRepository users, UserSessions sessions, ApplicationEventPublisher events, Clock clock) {
		this.users = users;
		this.sessions = sessions;
		this.events = events;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public void requireSanctionable(UUID userId, UUID moderatorId) {
		User user = existing(userId);
		if (user.getId().equals(moderatorId) || user.isAdmin()) {
			throw new OperationNotAllowedException(ErrorCodes.ADMIN_TARGET_FORBIDDEN,
					"Staff accounts and your own account cannot be sanctioned.");
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void suspend(UUID userId, Instant until) {
		User user = existing(userId);
		Instant now = clock.instant();
		user.suspend(until, now);
		sessions.endAll(userId, RevokeReason.SANCTION);
		events.publishEvent(new UserSanctioned(userId, SanctionType.SUSPENSION, until, now));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void ban(UUID userId) {
		User user = existing(userId);
		Instant now = clock.instant();
		user.ban(now);
		sessions.endAll(userId, RevokeReason.SANCTION);
		events.publishEvent(new UserSanctioned(userId, SanctionType.BAN, null, now));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void restore(UUID userId) {
		User user = users.getRequired(userId);
		if (!user.isSanctioned()) {
			return;
		}
		Instant now = clock.instant();
		user.liftSanction(now);
		events.publishEvent(new SanctionLifted(userId, now));
	}

	private User existing(UUID userId) {
		User user = users.getRequired(userId);
		if (user.isDeleted()) {
			throw new ResourceNotFoundException(ErrorCodes.USER_NOT_FOUND, "User not found.");
		}
		return user;
	}

}
