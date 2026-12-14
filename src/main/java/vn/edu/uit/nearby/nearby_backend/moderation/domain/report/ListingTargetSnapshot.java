package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.Map;
import java.util.UUID;

/**
 * A reported listing (A10): its public facts, never the exact pin.
 */
public record ListingTargetSnapshot(UUID listingId, UUID sellerId, String title, String status,
		long priceVnd) implements TargetSnapshot {

	@Override
	public ReportTargetType targetType() {
		return ReportTargetType.LISTING;
	}

	@Override
	public String targetId() {
		return listingId.toString();
	}

	@Override
	public UUID targetUserId() {
		return sellerId;
	}

	@Override
	public Map<String, Object> toDocument() {
		return Map.of("targetType", targetType().name(), "listingId", targetId(), "sellerId", sellerId.toString(),
				"title", title, "status", status, "priceVnd", priceVnd);
	}

}
