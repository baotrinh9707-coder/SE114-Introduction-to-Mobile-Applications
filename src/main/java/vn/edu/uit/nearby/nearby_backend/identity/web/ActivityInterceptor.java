package vn.edu.uit.nearby.nearby_backend.identity.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import vn.edu.uit.nearby.nearby_backend.identity.application.ActivityTracker;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;

/**
 * Every authenticated API request counts as activity of its user (ch4
 * {@code users.last_active_at}, FR-AD-04 DAU, plan D13).
 */
@Configuration(proxyBeanMethods = false)
class ActivityInterceptor implements HandlerInterceptor, WebMvcConfigurer {

	private final ActivityTracker tracker;

	ActivityInterceptor(ActivityTracker tracker) {
		this.tracker = tracker;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(this).addPathPatterns(ApiPaths.API_PATTERN);
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		CurrentUser.id().ifPresent(tracker::touch);
		return true;
	}

}
