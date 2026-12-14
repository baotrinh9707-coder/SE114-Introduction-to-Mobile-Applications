package vn.edu.uit.nearby.nearby_backend.chat.application;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummary;
import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * What the trade system messages and notifications show: listing titles, names, prices
 * and times in Vietnamese (UTC+7, {@code dd/MM/yyyy HH:mm}, section 5 formats).
 */
@Component
public class TradeContext {

	private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VIETNAM);

	private static final String UNKNOWN_LISTING = "tin đăng";

	private static final String UNKNOWN_USER = "Người dùng";

	private final ListingLookup listings;

	private final UserSummaries users;

	private final TransactionLookup transactions;

	TradeContext(ListingLookup listings, UserSummaries users, TransactionLookup transactions) {
		this.listings = listings;
		this.users = users;
		this.transactions = transactions;
	}

	public String listingTitle(UUID listingId) {
		return listings.find(listingId).map(ListingSnapshot::title).orElse(UNKNOWN_LISTING);
	}

	public String name(UUID userId) {
		Map<UUID, UserSummary> summaries = users.summariesOf(Set.of(userId));
		UserSummary summary = summaries.get(userId);
		return summary == null ? UNKNOWN_USER : summary.displayName();
	}

	public Optional<TransactionSnapshot> transaction(UUID transactionId) {
		return transactions.find(transactionId);
	}

	/**
	 * 450000 is "450.000 ₫".
	 */
	public static String price(long vnd) {
		return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(vnd) + " ₫";
	}

	public static String time(Instant instant) {
		return TIME.format(instant);
	}

}
