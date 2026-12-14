package vn.edu.uit.nearby.nearby_backend.transaction.web;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment.MeetingPlan;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.CancelReason;

/**
 * Request bodies of the transaction API (field group TRX).
 */
public final class TradeRequests {

	private TradeRequests() {
	}

	@Schema(description = "UC-TX-01: an offer, or a request for a free item at price 0 (A20)")
	public record CreateOffer(@NotNull UUID listingId, @NotNull @PositiveOrZero Long price,
			@Size(max = 300) @Nullable String note) {

	}

	@Schema(description = "The transaction version the caller saw (optimistic lock, FR-TX-13)")
	public record VersionOnly(@NotNull Long version) {

	}

	@Schema(description = "UC-TX-03 reject with an optional reason")
	public record Reject(@NotNull Long version, @Size(max = 200) @Nullable String reason) {

	}

	@Schema(description = "UC-TX-09: reason code CHANGED_MIND, ITEM_UNAVAILABLE, PRICE_DISAGREEMENT, "
			+ "COUNTERPART_NO_SHOW or OTHER, and a note")
	public record Cancel(@NotNull Long version, @NotNull CancelReason reasonCode,
			@Size(max = 200) @Nullable String note) {

	}

	@Schema(description = "UC-TX-05: reserve the listing for a chat partner; price defaults to the list price")
	public record Reserve(@NotNull UUID listingId, @NotNull UUID buyerId, @PositiveOrZero @Nullable Long price) {

	}

	@Schema(description = "UC-LS-05: mark the listing sold. Without an ACCEPTED transaction, buyerId names the chat "
			+ "partner; with one, buyerId may be omitted. Price defaults to the list price")
	public record MarkSold(@NotNull UUID listingId, @Nullable UUID buyerId, @PositiveOrZero @Nullable Long price) {

	}

	@Schema(name = "MeetingPointRequest", description = "A meeting point; only the two parties see it (BR-05)")
	public record Point(@NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {

	}

	@Schema(description = "FR-TX-07: time in the future, place name, optional point and note (A19)")
	public record Meeting(@NotNull Instant meetAt, @NotBlank @Size(max = 100) String placeName,
			@Valid @Nullable Point point, @Size(max = 200) @Nullable String note) {

		MeetingPlan toPlan() {
			Point at = point;
			return new MeetingPlan(meetAt, placeName, at == null ? null : new GeoPoint(at.latitude(), at.longitude()),
					note);
		}

	}

	public record CheckIn(@NotNull UUID nonce, @NotNull @Valid Point point,
			@NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") Double accuracyMeters,
			@NotNull Instant fixTime) {

	}

}
