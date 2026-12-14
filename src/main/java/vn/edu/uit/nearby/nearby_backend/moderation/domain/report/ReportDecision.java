package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * UC-AD-02 step 5: who decides and why (FR-MD-02 "lý do bắt buộc").
 */
public record ReportDecision(UUID moderatorId, @Nullable String reason) {

}
