package vn.edu.uit.nearby.nearby_backend.shared.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import vn.edu.uit.nearby.nearby_backend.shared.config.SchedulingConfig;

/**
 * ADR-12 / decision P-3: scheduled jobs run only on an instance with the worker role; the
 * default (no setting) keeps every role, so one local instance still runs its jobs.
 */
class RuntimeRoleTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(SchedulingConfig.class);

	@ParameterizedTest(name = "roles \"{0}\" → scheduling {1}")
	@CsvSource(delimiter = '|',
			value = { "api,realtime,worker | true", "worker | true", " Worker , api | true", "api,realtime | false",
					"api | false", "realtime | false" })
	@DisplayName("ADR-12: @EnableScheduling is active only with the worker role")
	void schedulingFollowsTheWorkerRole(String roles, boolean scheduling) {
		runner.withPropertyValues(RuntimeRole.PROPERTY + "=" + roles)
			.run(context -> assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class))
				.hasSize(scheduling ? 1 : 0));
	}

	@Test
	@DisplayName("without a setting an instance takes all three roles (local run, tests)")
	void defaultIsAllRoles() {
		runner.run(context -> {
			assertThat(RuntimeRole.of(context.getEnvironment())).containsExactlyInAnyOrder(RuntimeRole.values());
			assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).hasSize(1);
		});
	}

	@ParameterizedTest(name = "\"{0}\" stops the start")
	@CsvSource(delimiter = '|', value = { "wroker", "api,jobs", "' , '" })
	@DisplayName("an unknown or empty role list stops the start instead of silently dropping the jobs")
	void rejectsTypos(String roles) {
		runner.withPropertyValues(RuntimeRole.PROPERTY + "=" + roles).run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining(RuntimeRole.PROPERTY);
		});
	}

}
