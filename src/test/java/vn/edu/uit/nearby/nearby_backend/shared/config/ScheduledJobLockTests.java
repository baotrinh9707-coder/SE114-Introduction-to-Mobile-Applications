package vn.edu.uit.nearby.nearby_backend.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import vn.edu.uit.nearby.nearby_backend.NearbyBackendApplication;

/**
 * NFR-20 (register X-W2): every scheduled job takes a ShedLock lock with its own name, so
 * a second instance never runs the same tick. The only exception renews this instance's
 * own WebSocket sessions and must run on every instance.
 */
class ScheduledJobLockTests {

	/** Per-instance work: presence of the sessions connected to this JVM (FR-CH-07). */
	private static final Set<String> PER_INSTANCE = Set.of("RedisUserPresence.renewLocalSessions");

	private static List<Method> scheduledMethods() {
		ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
		List<Method> methods = new ArrayList<>();
		for (BeanDefinition definition : scanner
			.findCandidateComponents(NearbyBackendApplication.class.getPackageName())) {
			Class<?> type = ClassUtils.resolveClassName(definition.getBeanClassName(), null);
			Arrays.stream(type.getDeclaredMethods())
				.filter(method -> method.isAnnotationPresent(Scheduled.class))
				.forEach(methods::add);
		}
		return methods;
	}

	private static String label(Method method) {
		return method.getDeclaringClass().getSimpleName() + "." + method.getName();
	}

	@Test
	@DisplayName("NFR-20: every @Scheduled job except per-instance work has a @SchedulerLock")
	void everyJobIsLocked() {
		List<Method> methods = scheduledMethods();

		assertThat(methods).hasSizeGreaterThanOrEqualTo(20);
		assertThat(methods).filteredOn(method -> !PER_INSTANCE.contains(label(method)))
			.allSatisfy(method -> assertThat(method.getAnnotation(SchedulerLock.class)).as(label(method)).isNotNull());
		assertThat(methods).filteredOn(method -> PER_INSTANCE.contains(label(method)))
			.allSatisfy(method -> assertThat(method.getAnnotation(SchedulerLock.class)).as(label(method)).isNull());
	}

	@Test
	@DisplayName("lock names are unique, fit the shedlock.name column and start with the module")
	void namesAreUnique() {
		List<SchedulerLock> locks = scheduledMethods().stream()
			.map(method -> method.getAnnotation(SchedulerLock.class))
			.filter(lock -> lock != null)
			.toList();

		assertThat(locks).extracting(SchedulerLock::name).doesNotHaveDuplicates().allSatisfy(name -> {
			assertThat(name).hasSizeLessThanOrEqualTo(64);
			assertThat(name).matches("[a-z]+\\.[A-Z]\\w+\\.\\w+");
		});
	}

}
