package vn.edu.uit.nearby.nearby_backend.transaction.domain;

/**
 * Why the system closes an open transaction without a party asking ({@code tab:sm-tx}):
 * another offer was accepted or the listing was reserved or sold, the listing is gone
 * (SOLD outside, REMOVED, DELETED), or a party was sanctioned (FR-TX-15). An OFFERED
 * transaction becomes REJECTED; an ACCEPTED one becomes CANCELLED with reason OTHER and
 * this cause as the note, without a penalty for the other party.
 */
public enum SystemClosure {

	/**
	 * Only for OFFERED: another transaction now holds the listing.
	 */
	LISTING_TAKEN,

	LISTING_UNAVAILABLE,

	SANCTION

}
