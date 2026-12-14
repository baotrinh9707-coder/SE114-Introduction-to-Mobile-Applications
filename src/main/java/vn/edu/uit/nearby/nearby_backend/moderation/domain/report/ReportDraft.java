package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * What the reporter enters on A34 (FR-MD-01 "lý do, mô tả, ảnh").
 *
 * @param reasonId a {@code report_reasons.id} valid for the target type, checked by the
 * caller
 * @param description at most 500 characters
 */
public record ReportDraft(UUID reporterId, short reasonId, @Nullable String description, EvidenceKeys evidence) {

}
