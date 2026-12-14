package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;

@Component
public class TokenService {

	private static final String HMAC_SHA256 = "HmacSHA256";

	private final JwtEncoder jwtEncoder;

	private final JwtProperties properties;

	private final Clock clock;

	private final SecureRandom secureRandom = new SecureRandom();

	public TokenService(JwtEncoder jwtEncoder, JwtProperties properties, Clock clock) {
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
		this.clock = clock;
	}

	public AccessToken issueAccessToken(UUID userId, String role) {
		return encode(claimsFor(userId, role).build());
	}

	/**
	 * @param sessionId the refresh token family of the session, read back with
	 * {@link CurrentUser#sessionId()}
	 */
	public AccessToken issueAccessToken(UUID userId, String role, UUID sessionId) {
		return encode(claimsFor(userId, role).claim(SecurityConstants.SESSION_CLAIM, sessionId.toString()).build());
	}

	/**
	 * Access token of an Admin Console session (FR-AD-01, NFR-30): role ADMIN, the Admin
	 * Console roles, client ADMIN_WEB and {@code mfa = true} because password and TOTP
	 * were both checked. Only these tokens pass {@link AdminSessionAuthorizationManager}.
	 * @param notAfter end of the session; the token never outlives it
	 */
	public AccessToken issueAdminAccessToken(UUID userId, UUID sessionId, Set<AdminRole> adminRoles, Instant notAfter) {
		JwtClaimsSet.Builder claims = claimsFor(userId, Roles.ADMIN)
			.claim(SecurityConstants.SESSION_CLAIM, sessionId.toString())
			.claim(SecurityConstants.ADMIN_ROLES_CLAIM, adminRoles.stream().map(AdminRole::name).sorted().toList())
			.claim(SecurityConstants.CLIENT_CLAIM, SecurityConstants.ADMIN_WEB_CLIENT)
			.claim(SecurityConstants.MFA_CLAIM, true);
		Instant regularExpiry = clock.instant().plus(properties.accessTokenTtl());
		if (notAfter.isBefore(regularExpiry)) {
			claims.expiresAt(notAfter);
		}
		return encode(claims.build());
	}

	/**
	 * Moderation plan D4: a sanctioned account cannot sign in, yet must reach A36 to
	 * appeal (FR-MD-06). This token carries role APPEAL and the one sanction it may read
	 * and appeal, for {@link SecurityConstants#APPEAL_TOKEN_TTL}.
	 */
	public AccessToken issueAppealToken(UUID userId, UUID sanctionId) {
		Instant issuedAt = clock.instant();
		return encode(claimsFor(userId, Roles.APPEAL).expiresAt(issuedAt.plus(SecurityConstants.APPEAL_TOKEN_TTL))
			.claim(SecurityConstants.APPEAL_SANCTION_CLAIM, sanctionId.toString())
			.build());
	}

	private JwtClaimsSet.Builder claimsFor(UUID userId, String role) {
		Instant issuedAt = clock.instant();
		return JwtClaimsSet.builder()
			.issuer(properties.issuer())
			.subject(userId.toString())
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plus(properties.accessTokenTtl()))
			.id(UUID.randomUUID().toString())
			.claim(SecurityConstants.ROLES_CLAIM, List.of(role));
	}

	private AccessToken encode(JwtClaimsSet claims) {
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		String value = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		return new AccessToken(value, claims.getExpiresAt());
	}

	public RefreshToken issueRefreshToken() {
		byte[] bytes = new byte[SecurityConstants.REFRESH_TOKEN_BYTES];
		secureRandom.nextBytes(bytes);
		String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		return new RefreshToken(value, sha256Hex(value), clock.instant().plus(properties.refreshTokenTtl()));
	}

	public static String sha256Hex(String token) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is required by every JVM", ex);
		}
	}

	public static String hmacSha256Hex(String secret, String value) {
		try {
			Mac mac = Mac.getInstance(HMAC_SHA256);
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
			return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException | InvalidKeyException ex) {
			throw new IllegalStateException("HmacSHA256 is required by every JVM", ex);
		}
	}

	public record AccessToken(String value, Instant expiresAt) {
	}

	public record RefreshToken(String value, String hash, Instant expiresAt) {
	}

}
