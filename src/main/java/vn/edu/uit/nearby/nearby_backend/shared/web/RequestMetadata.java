package vn.edu.uit.nearby.nearby_backend.shared.web;

import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Who called an admin endpoint from where, kept for {@code audit_log} (FR-AD-03: "IP",
 * {@code user_agent}, {@code request_id}). {@link RequestMetadataFilter} captures it once
 * per admin request; outside such a request (jobs, listeners) there is none.
 *
 * @param ip the client address as seen after the trusted proxy
 * @param userAgent at most 200 characters
 * @param requestId the caller's {@code X-Request-Id} or a generated one, at most 64
 * characters
 */
public record RequestMetadata(@Nullable String ip, @Nullable String userAgent, String requestId) {

	static final String ATTRIBUTE = RequestMetadata.class.getName();

	public static Optional<RequestMetadata> current() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes == null) {
			return Optional.empty();
		}
		return Optional.ofNullable(attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST))
			.filter(RequestMetadata.class::isInstance)
			.map(RequestMetadata.class::cast);
	}

}
