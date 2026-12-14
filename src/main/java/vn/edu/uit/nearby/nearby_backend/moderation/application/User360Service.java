package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.areaverification.VerificationHistory;
import vn.edu.uit.nearby.nearby_backend.areaverification.VerificationHistory.VerificationAttempt;
import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserProfiles;
import vn.edu.uit.nearby.nearby_backend.identity.UserProfiles.UserProfile;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService.SanctionView;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.Dispute;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.Report;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.DisputeRepository;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.CurrentReputation;
import vn.edu.uit.nearby.nearby_backend.reputation.ReputationLookup;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-AD-07 (FR-MD-09, W05): profile, sanctions, reports by and about the user,
 * transactions, disputes, area verification history and device signals, read through the
 * modules' facades. Every open writes one {@code USER_360_VIEWED} audit row (plan R14);
 * the exact point of an attempt exists only until it is purged (90 days, BR-05).
 */
@Service
public class User360Service {

	static final int RECENT = 20;

	private static final String USER_TARGET = "USER";

	private final UserProfiles profiles;

	private final SanctionService sanctions;

	private final ReportRepository reports;

	private final DisputeRepository disputes;

	private final TransactionLookup transactions;

	private final ReputationLookup reputations;

	private final VerificationHistory verifications;

	private final AdminAudit audit;

	User360Service(UserProfiles profiles, SanctionService sanctions, ReportRepository reports,
			DisputeRepository disputes, TransactionLookup transactions, ReputationLookup reputations,
			VerificationHistory verifications, AdminAudit audit) {
		this.profiles = profiles;
		this.sanctions = sanctions;
		this.reports = reports;
		this.disputes = disputes;
		this.transactions = transactions;
		this.reputations = reputations;
		this.verifications = verifications;
		this.audit = audit;
	}

	/**
	 * A report in User 360; the moderator sees both sides.
	 */
	public record ReportLine(UUID id, ReportTargetType targetType, String targetId, UUID reporterId, UUID targetUserId,
			ReportStatus status, @Nullable String actionTaken, Instant createdAt) {

	}

	public record DisputeLine(UUID id, DisputeType type, UUID transactionId, UUID raisedBy, UUID againstUserId,
			DisputeStatus status, Instant createdAt, @Nullable Instant resolvedAt) {

	}

	public record User360(UserProfile profile, CurrentReputation reputation, List<SanctionView> sanctions,
			List<ReportLine> reportsFiled, List<ReportLine> reportsAbout, List<TransactionSnapshot> transactions,
			List<DisputeLine> disputes, List<VerificationAttempt> areaVerifications) {

	}

	/**
	 * @throws ResourceNotFoundException 404 {@code USER_NOT_FOUND}
	 */
	@Transactional
	public User360 open(UUID moderatorId, UUID userId) {
		UserProfile profile = profiles.profileOf(userId)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.USER_NOT_FOUND, "User not found."));
		audit.record(AuditRecord.of(moderatorId, ModerationAuditAction.USER_360_VIEWED.name(), USER_TARGET, userId));
		PageRequest recent = PageRequest.ofSize(RECENT);
		return new User360(profile, reputations.current(userId), sanctions.mine(userId),
				reports.findByReporterIdOrderByCreatedAtDesc(userId, recent)
					.stream()
					.map(User360Service::lineOf)
					.toList(),
				reports.findByTargetUserIdOrderByCreatedAtDesc(userId, recent)
					.stream()
					.map(User360Service::lineOf)
					.toList(),
				transactions.recentOf(userId, RECENT),
				disputes.findLatestOfParty(userId, recent).stream().map(User360Service::lineOf).toList(),
				verifications.latestOf(userId));
	}

	private static ReportLine lineOf(Report report) {
		return new ReportLine(report.getId(), report.getTargetType(), report.getTargetId(), report.getReporterId(),
				report.getTargetUserId(), report.getStatus(),
				report.getActionTaken() == null ? null : report.getActionTaken().name(), report.getCreatedAt());
	}

	private static DisputeLine lineOf(Dispute dispute) {
		return new DisputeLine(dispute.getId(), dispute.getType(), dispute.getTransactionId(), dispute.getRaisedBy(),
				dispute.getAgainstUserId(), dispute.getStatus(), dispute.getCreatedAt(), dispute.getResolvedAt());
	}

}
