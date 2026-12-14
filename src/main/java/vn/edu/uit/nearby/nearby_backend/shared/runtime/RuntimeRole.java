package vn.edu.uit.nearby.nearby_backend.shared.runtime;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.core.env.Environment;

/**
 * ADR-12: one artifact, three runtime roles. An instance takes the roles listed in
 * {@code app.runtime.roles} ({@code APP_RUNTIME_ROLES}); by default it takes all three,
 * so a single local instance behaves as before. R1 production (ch2 "2 bản sao api và
 * realtime; 1 bản sao worker"): the two web replicas run {@code api,realtime}, the worker
 * replica {@code worker}.
 * <p>
 * Only {@link #WORKER} changes behaviour in R1: scheduled jobs run only where it is set
 * (decision P-3). {@code api} and {@code realtime} always run together in R1, so they are
 * accepted for the deployment's sake and switch nothing off.
 */
public enum RuntimeRole {

	API, REALTIME, WORKER;

	public static final String PROPERTY = "app.runtime.roles";

	/**
	 * @throws IllegalStateException for an unknown role or an empty list, so a typo stops
	 * the start instead of silently disabling every job
	 */
	public static Set<RuntimeRole> of(Environment environment) {
		String value = environment.getProperty(PROPERTY, "api,realtime,worker");
		List<String> names = List.of(value.split(","))
			.stream()
			.map(String::trim)
			.filter(name -> !name.isEmpty())
			.toList();
		if (names.isEmpty()) {
			throw new IllegalStateException(PROPERTY + " is empty; use api, realtime and/or worker");
		}
		Set<RuntimeRole> roles = EnumSet.noneOf(RuntimeRole.class);
		for (String name : names) {
			try {
				roles.add(valueOf(name.toUpperCase(Locale.ROOT)));
			}
			catch (IllegalArgumentException ex) {
				throw new IllegalStateException(
						"Unknown runtime role '" + name + "' in " + PROPERTY + "; use api, realtime and/or worker", ex);
			}
		}
		return roles;
	}

}
