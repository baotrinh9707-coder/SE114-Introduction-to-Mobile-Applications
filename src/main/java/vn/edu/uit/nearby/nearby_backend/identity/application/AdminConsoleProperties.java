package vn.edu.uit.nearby.nearby_backend.identity.application;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Admin Console sign-in (FR-AD-01, NFR-30). The session limits are FR-AD-01 text, not
 * {@code tab:params} keys (plan section 1), so they live in configuration.
 *
 * @param totpAesKey base64 of the 32-byte AES-256 key that encrypts the TOTP seeds
 * ({@code ADMIN_TOTP_AES_KEY}); empty = admin login answers 503 {@code TOTP_UNAVAILABLE}
 * @param sessionMaxDuration absolute life of an admin-web session (8 h)
 * @param idleTimeout a session not refreshed for longer ends (30 min, plan D17)
 * @param stepTokenTtl life of the enrollment and password-change step tokens
 * @param totpIssuer the issuer shown by authenticator apps
 */
@ConfigurationProperties("app.identity.admin")
public record AdminConsoleProperties(@DefaultValue("") String totpAesKey,
		@DefaultValue("8h") Duration sessionMaxDuration, @DefaultValue("30m") Duration idleTimeout,
		@DefaultValue("10m") Duration stepTokenTtl, @DefaultValue("Nearby Admin") String totpIssuer) {

}
