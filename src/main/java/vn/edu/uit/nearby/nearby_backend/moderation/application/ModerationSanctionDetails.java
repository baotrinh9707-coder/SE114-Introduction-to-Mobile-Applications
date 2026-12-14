package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.SanctionRepository;

/**
 * Plan D4: the sign-in refusal of a SUSPENDED or BANNED account names the sanction, its
 * reason and the last day to appeal (FR-ID-19, FR-MD-06).
 */
@Component
class ModerationSanctionDetails implements SanctionDetails {

	private final SanctionRepository sanctions;

	private final ModerationParameters parameters;

	ModerationSanctionDetails(SanctionRepository sanctions, ModerationParameters parameters) {
		this.sanctions = sanctions;
		this.parameters = parameters;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ActiveSanction> activeAccountSanctionOf(UUID userId) {
		return sanctions.findActiveAccountSanction(userId)
			.map(sanction -> new ActiveSanction(sanction.getId(), sanction.getReason(),
					sanction.appealWindow(parameters.appealRules().window()).closesAt()));
	}

}
