/**
 * Payment (SRS 3.7): payment methods, payout accounts, VietQR, Safe Payment through
 * provider gateways, the double-entry ledger, release, payouts and refunds. Depends on
 * Transaction (prices, parties, state, hold; the payment status copy), never the reverse
 * (plan PD-1).
 */
@ApplicationModule(displayName = "Payment", allowedDependencies = { "shared", "identity", "transaction" })
package vn.edu.uit.nearby.nearby_backend.payment;

import org.springframework.modulith.ApplicationModule;
