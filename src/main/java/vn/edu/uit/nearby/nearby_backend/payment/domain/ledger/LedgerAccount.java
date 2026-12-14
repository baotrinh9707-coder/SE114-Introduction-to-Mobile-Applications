package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

/**
 * The five accounts of the double-entry ledger (FR-PM-06). SELLER_PAYABLE is owned by the
 * seller and REFUND_PAYABLE by the buyer ({@code owner_user_id}).
 */
public enum LedgerAccount {

	GATEWAY_CLEARING, ESCROW_LIABILITY, SELLER_PAYABLE, PLATFORM_FEE_REVENUE, REFUND_PAYABLE

}
