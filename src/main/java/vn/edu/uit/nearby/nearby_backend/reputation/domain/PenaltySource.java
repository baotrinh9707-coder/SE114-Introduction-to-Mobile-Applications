package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;

/**
 * What caused a penalty: the appointment of a no-show, the transaction of a late
 * cancellation or the upheld report.
 *
 * @param transactionId null for a report
 */
public record PenaltySource(UUID userId, PenaltyKind kind, UUID sourceId, @Nullable UUID transactionId,
		Instant occurredAt) {

}
