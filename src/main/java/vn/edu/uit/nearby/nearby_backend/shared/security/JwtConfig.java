package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;

@Configuration(proxyBeanMethods = false)
public class JwtConfig {

	@Bean
	SecretKey jwtSigningKey(JwtProperties properties) {
		return new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
	}

	/**
	 * Modules contribute extra checks (for example rejecting tokens of a locked account)
	 * by declaring an {@code OAuth2TokenValidator<Jwt>} bean.
	 */
	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSigningKey, JwtProperties properties,
			ObjectProvider<OAuth2TokenValidator<Jwt>> moduleValidators) {
		return jwtDecoder(jwtSigningKey, properties, moduleValidators.orderedStream().toList());
	}

	JwtDecoder jwtDecoder(SecretKey jwtSigningKey, JwtProperties properties,
			List<OAuth2TokenValidator<Jwt>> moduleValidators) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey)
			.macAlgorithm(MacAlgorithm.HS256)
			.build();
		List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
		validators.add(JwtValidators.createDefaultWithIssuer(properties.issuer()));
		validators.addAll(moduleValidators);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
		return decoder;
	}

	/**
	 * {@code roles} become {@code ROLE_*}; the Admin Console roles of an admin-web token
	 * become the {@code PERM_*} authorities of their permissions
	 * ({@code tab:perm-admin}).
	 */
	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
		roles.setAuthoritiesClaimName(SecurityConstants.ROLES_CLAIM);
		roles.setAuthorityPrefix(SecurityConstants.AUTHORITY_PREFIX);
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(jwt -> {
			List<GrantedAuthority> authorities = new ArrayList<>(roles.convert(jwt));
			AdminRole.permissionsOf(adminRolesOf(jwt))
				.forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission.authority())));
			return authorities;
		});
		return converter;
	}

	private static List<AdminRole> adminRolesOf(Jwt jwt) {
		List<String> names = jwt.getClaimAsStringList(SecurityConstants.ADMIN_ROLES_CLAIM);
		if (names == null) {
			return List.of();
		}
		return names.stream()
			.filter(name -> Arrays.stream(AdminRole.values()).anyMatch(role -> role.name().equals(name)))
			.map(AdminRole::valueOf)
			.toList();
	}

}
