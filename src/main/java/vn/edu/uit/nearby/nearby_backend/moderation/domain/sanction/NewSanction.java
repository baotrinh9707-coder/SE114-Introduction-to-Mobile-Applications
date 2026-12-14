package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * UC-AD-04 input (FR-MD-05 "Loại, thời hạn, lý do, báo cáo liên quan").
 *
 * @param durationDays 1, 7 or 30 for a SUSPENSION, null otherwise
 * @param reportId the upheld report that led to the sanction, if any
 */
public record NewSanction(UUID userId, SanctionType type, @Nullable Integer durationDays, @Nullable String reason,
		@Nullable UUID reportId, UUID issuedBy) {

}
