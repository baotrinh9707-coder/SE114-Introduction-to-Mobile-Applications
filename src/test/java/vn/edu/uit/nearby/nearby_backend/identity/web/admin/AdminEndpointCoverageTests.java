package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * FR-AD-02 / plan A3: no admin endpoint may be reachable with only an admin-web session;
 * each one names the permission of its screen group.
 */
@IntegrationTest
class AdminEndpointCoverageTests {

	private static final Set<String> PERMISSION_EXPRESSIONS = AdminPermissions.expressions();

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	RequestMappingHandlerMapping handlerMapping;

	@Test
	@DisplayName("FR-AD-02: every /api/v1/admin/** handler outside /admin/auth/** carries an AdminPermissions @PreAuthorize")
	void everyAdminHandlerNamesItsPermission() {
		List<String> adminHandlers = new ArrayList<>();
		List<String> unguarded = new ArrayList<>();
		for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
			boolean isAdmin = entry.getKey()
				.getPatternValues()
				.stream()
				.anyMatch(path -> path.startsWith(ApiPaths.ADMIN_BASE + "/")
						&& !path.startsWith(ApiPaths.ADMIN_AUTH_BASE + "/"));
			if (!isAdmin) {
				continue;
			}
			String name = entry.getKey().getPatternValues() + " " + entry.getValue().getMethod().getName();
			adminHandlers.add(name);
			if (!PERMISSION_EXPRESSIONS.contains(expressionOf(entry.getValue()))) {
				unguarded.add(name);
			}
		}

		assertThat(adminHandlers).as("admin handlers found").hasSizeGreaterThanOrEqualTo(18);
		assertThat(unguarded).as("admin handlers without an AdminPermissions @PreAuthorize").isEmpty();
	}

	private static String expressionOf(HandlerMethod handler) {
		PreAuthorize onMethod = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), PreAuthorize.class);
		if (onMethod != null) {
			return onMethod.value();
		}
		PreAuthorize onType = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), PreAuthorize.class);
		return onType == null ? "" : onType.value();
	}

}
