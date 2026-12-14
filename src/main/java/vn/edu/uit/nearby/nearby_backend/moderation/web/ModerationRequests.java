package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.OpenDispute;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.BulkDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.Decision;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.ReportOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportService.NewReport;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;

/**
 * The forms of A34, A35, A36 and W03, W06, W07 (dictionary field rules: report
 * description ≤ 500, dispute description and evidence ≤ 1000, decision notes ≤ 500, at
 * most three photos). Business rules (1/7/30 days, reason required, actions that fit)
 * stay in the domain, which answers with the SRS codes.
 */
final class ModerationRequests {

	static final int MAX_IMAGES = 3;

	/** C-27: a dispute and its added evidence carry at most 5 images. */
	static final int MAX_DISPUTE_IMAGES = 5;

	private ModerationRequests() {
	}

	private static List<UUID> orEmpty(@Nullable List<UUID> ids) {
		return ids == null ? List.of() : ids;
	}

	// ---- user (A34, A35, A36) ----

	@Schema(name = "UploadEvidenceImageRequest")
	record UploadEvidenceImage(
			@Schema(description = "image/jpeg, image/png or image/webp") @NotBlank String contentType,
			@Schema(description = "Declared size in bytes, at most image.max_bytes") @NotNull @Min(1) Long sizeBytes) {

	}

	@Schema(name = "CreateReportRequest")
	record CreateReport(@NotNull ReportTargetType targetType,
			@Schema(description = "A UUID, or the number of a chat message for MESSAGE") @NotBlank @Size(
					max = 40) String targetId,
			@Schema(description = "An id from GET /report-reasons?targetType=") @NotNull Short reasonId,
			@Size(max = 500) @Nullable String description,
			@Schema(description = "READY evidence photos of the caller") @Size(
					max = MAX_IMAGES) @Nullable List<@NotNull UUID> evidenceImageIds) {

		NewReport toNewReport(UUID reporterId) {
			return new NewReport(reporterId, targetType, targetId, reasonId, description, orEmpty(evidenceImageIds));
		}

	}

	@Schema(name = "OpenDisputeRequest")
	record OpenDisputeForm(@NotNull DisputeType type,
			@Schema(description = "For TRANSACTION and PAYMENT") @Nullable UUID transactionId,
			@Schema(description = "For REVIEW: the review about the caller") @Nullable UUID reviewId,
			@Schema(description = "For NO_SHOW: the appointment the partner reported") @Nullable UUID appointmentId,
			@Schema(description = "Free code chosen on A35, e.g. NOT_AS_DESCRIBED") @NotBlank @Size(
					max = 30) String reasonCode,
			@NotBlank @Size(max = 1000) String description,
			@Size(max = MAX_DISPUTE_IMAGES) @Nullable List<@NotNull UUID> evidenceImageIds) {

		OpenDispute toOpenDispute(UUID userId) {
			return new OpenDispute(userId, type, transactionId, reviewId, appointmentId, reasonCode, description,
					orEmpty(evidenceImageIds));
		}

	}

	@Schema(name = "AddDisputeEvidenceRequest")
	record AddEvidence(@Size(max = 1000) @Nullable String text,
			@Size(max = MAX_DISPUTE_IMAGES) @Nullable List<@NotNull UUID> imageIds) {

		List<UUID> images() {
			return orEmpty(imageIds);
		}

	}

	@Schema(name = "AppealRequest")
	record AppealForm(@NotBlank @Size(max = 1000) String statement) {

	}

	// ---- staff (W03, W06, W07) ----

	@Schema(name = "ModerationVersionRequest")
	record VersionOnly(@Schema(description = "The version shown on the screen") @NotNull Long version) {

	}

	@Schema(name = "ReassignReportRequest")
	record Reassign(@NotNull Long version, @NotNull UUID assigneeId, @Size(max = 500) @Nullable String reason) {

	}

	@Schema(name = "ReportDecisionRequest")
	record ReportDecision(@NotNull Long version, @NotNull ReportOutcome outcome,
			@Schema(description = "For UPHELD; omitted means NONE") @Nullable ReportAction action,
			@Schema(description = "1, 7 or 30, only with SUSPEND") @Nullable Integer durationDays,
			@Schema(description = "Shown to the sanctioned user and kept in the audit log") @Size(
					max = 500) @Nullable String reason) {

		Decision toDecision(UUID moderatorId) {
			return new Decision(moderatorId, version, outcome, action, durationDays, reason);
		}

	}

	@Schema(name = "ReportVersion")
	record ReportVersion(@NotNull UUID id, @NotNull Long version) {

	}

	@Schema(name = "BulkReportDecisionRequest")
	record BulkReportDecision(@NotEmpty @Size(max = 50) List<@Valid @NotNull ReportVersion> reports,
			@NotNull ReportOutcome outcome, @Nullable ReportAction action, @Nullable Integer durationDays,
			@Size(max = 500) @Nullable String reason) {

		BulkDecision toDecision(UUID moderatorId) {
			Map<UUID, Long> versions = new LinkedHashMap<>();
			reports.forEach(report -> versions.put(report.id(), report.version()));
			return new BulkDecision(moderatorId, versions, outcome, action, durationDays, reason);
		}

	}

	@Schema(name = "IssueSanctionRequest")
	record IssueSanction(@NotNull UUID userId, @NotNull SanctionType type,
			@Schema(description = "1, 7 or 30, only with SUSPENSION") @Nullable Integer durationDays,
			@Size(max = 500) @Nullable String reason,
			@Schema(description = "The report this sanction follows, if any") @Nullable UUID reportId) {

		NewSanction toNewSanction(UUID moderatorId) {
			return new NewSanction(userId, type, durationDays, reason, reportId, moderatorId);
		}

	}

	@Schema(name = "ReasonRequest")
	record ReasonOnly(@Size(max = 500) @Nullable String reason) {

	}

	@Schema(name = "AppealDecisionRequest")
	record AppealDecision(@NotNull Long version, @NotNull AppealOutcome outcome,
			@Size(max = 500) @Nullable String note) {

	}

	@Schema(name = "DisputeResolutionRequest")
	record DisputeResolution(@NotNull Long version, @NotNull DisputeOutcome outcome,
			@Schema(description = "REFUND or RELEASE make it a proposal for Finance") @Size(
					max = 5) @Nullable List<@NotNull DisputeAction> actions,
			@Size(max = 1000) @Nullable String note) {

		List<DisputeAction> chosenActions() {
			return actions == null ? List.of() : actions;
		}

	}

	@Schema(name = "RejectProposalRequest")
	record RejectProposal(@NotNull Long version, @Size(max = 500) @Nullable String reason) {

	}

}
