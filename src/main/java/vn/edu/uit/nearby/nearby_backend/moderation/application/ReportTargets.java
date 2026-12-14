package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummary;
import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportedMessages;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportedMessages.MessageReportContext;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportedMessages.ReportedMessage;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ListingTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.MessageTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.MessageTargetSnapshot.SnapshotMessage;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTarget;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReviewTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.TargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.UserTargetSnapshot;
import vn.edu.uit.nearby.nearby_backend.reputation.ModeratedReview;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewModeration;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;

/**
 * Plan R2: turns what the reporter tapped into the report's target, its owner or author,
 * and the snapshot kept as evidence (FR-MD-01). A deleted target is 404 (UC-SP-01 E4); a
 * REMOVED listing can still be reported.
 */
@Component
class ReportTargets {

	private static final String DELETED = "DELETED";

	private static final String PUBLISHED = "PUBLISHED";

	private final ListingLookup listings;

	private final UserSummaries users;

	private final ReportedMessages messages;

	private final ReviewModeration reviews;

	private final JsonMapper jsonMapper;

	ReportTargets(ListingLookup listings, UserSummaries users, ReportedMessages messages, ReviewModeration reviews,
			JsonMapper jsonMapper) {
		this.listings = listings;
		this.users = users;
		this.messages = messages;
		this.reviews = reviews;
		this.jsonMapper = jsonMapper;
	}

	ReportTarget resolve(ReportTargetType type, String targetId, UUID reporterId) {
		TargetSnapshot snapshot = switch (type) {
			case LISTING -> listing(uuidOf(targetId));
			case USER -> user(uuidOf(targetId));
			case MESSAGE -> message(messageIdOf(targetId), reporterId);
			case REVIEW -> review(uuidOf(targetId));
		};
		return ReportTarget.of(snapshot, jsonMapper.writeValueAsString(snapshot.toDocument()));
	}

	private TargetSnapshot listing(UUID listingId) {
		ListingSnapshot listing = listings.find(listingId)
			.filter(found -> !DELETED.equals(found.status()))
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.LISTING_NOT_FOUND, "Listing not found."));
		return new ListingTargetSnapshot(listing.id(), listing.sellerId(), listing.title(), listing.status(),
				listing.priceVnd());
	}

	private TargetSnapshot user(UUID userId) {
		UserSummary user = users.summariesOf(List.of(userId))
			.values()
			.stream()
			.filter(found -> !found.deleted())
			.findFirst()
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.USER_NOT_FOUND, "User not found."));
		return new UserTargetSnapshot(user.id(), user.displayName());
	}

	private TargetSnapshot message(long messageId, UUID reporterId) {
		MessageReportContext context = messages.contextOf(messageId, reporterId);
		return new MessageTargetSnapshot(lineOf(context.message()), context.listingId(),
				context.previous().stream().map(ReportTargets::lineOf).toList());
	}

	private TargetSnapshot review(UUID reviewId) {
		ModeratedReview review = reviews.find(reviewId)
			.filter(found -> PUBLISHED.equals(found.status()))
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.REVIEW_NOT_FOUND, "Review not found."));
		return new ReviewTargetSnapshot(review.id(), review.reviewerId(), review.stars(), review.comment(),
				review.status());
	}

	private static SnapshotMessage lineOf(ReportedMessage message) {
		return new SnapshotMessage(message.id(), message.senderId(), message.type(), message.summary(),
				message.createdAt());
	}

	private static UUID uuidOf(String targetId) {
		try {
			return UUID.fromString(targetId);
		}
		catch (IllegalArgumentException ex) {
			throw InvalidRequestException.invalidField("targetId", "must be a UUID for this target type");
		}
	}

	private static long messageIdOf(String targetId) {
		try {
			return Long.parseLong(targetId);
		}
		catch (NumberFormatException ex) {
			throw InvalidRequestException.invalidField("targetId", "must be a message number");
		}
	}

}
