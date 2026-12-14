package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The optional IP allowlist of the admin API (NFR-30 "danh sách IP tuỳ chọn", plan D18).
 *
 * @param allowedCidrs addresses or CIDR ranges allowed on {@code /api/v1/admin/**}; empty
 * = any address
 */
@ConfigurationProperties("app.admin")
public record AdminNetworkProperties(@DefaultValue List<String> allowedCidrs) {

}
