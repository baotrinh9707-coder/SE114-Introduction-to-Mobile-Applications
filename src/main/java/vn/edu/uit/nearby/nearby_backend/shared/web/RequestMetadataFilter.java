package vn.edu.uit.nearby.nearby_backend.shared.web;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;

/**
 * Captures {@link RequestMetadata} for every request under {@code /api/v1/admin} and
 * echoes the request id, so a console error can be matched with its audit row.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestMetadataFilter extends OncePerRequestFilter {

	private static final int MAX_USER_AGENT = 200;

	private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !request.getRequestURI().startsWith(ApiPaths.ADMIN_BASE + "/");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String requestId = requestIdOf(request.getHeader(HeaderNames.REQUEST_ID));
		request.setAttribute(RequestMetadata.ATTRIBUTE, new RequestMetadata(request.getRemoteAddr(),
				truncated(request.getHeader(HttpHeaders.USER_AGENT)), requestId));
		response.setHeader(HeaderNames.REQUEST_ID, requestId);
		chain.doFilter(request, response);
	}

	private static String requestIdOf(@Nullable String header) {
		return header != null && REQUEST_ID.matcher(header).matches() ? header : UUID.randomUUID().toString();
	}

	private static @Nullable String truncated(@Nullable String userAgent) {
		if (userAgent == null || userAgent.length() <= MAX_USER_AGENT) {
			return userAgent;
		}
		return userAgent.substring(0, MAX_USER_AGENT);
	}

}
