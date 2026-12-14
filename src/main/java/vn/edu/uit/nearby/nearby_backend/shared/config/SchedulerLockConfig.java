package vn.edu.uit.nearby.nearby_backend.shared.config;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;

/**
 * NFR-20 (register X-W2): with several instances, each {@code @Scheduled} job runs on one
 * of them per tick. Every job carries {@code @SchedulerLock} with a unique name
 * ({@code ScheduledJobLockTests}); the lock lives in the {@code shedlock} table (V22) and
 * uses the database clock.
 * <p>
 * Defaults: a crashed instance frees the lock after 10 minutes; a finished run keeps it
 * 20 seconds ({@code app.scheduler-lock.lock-at-least-for}, 0 in the tests), so an
 * instance whose clock is a few seconds late cannot run the same cron tick again.
 */
@Configuration(proxyBeanMethods = false)
@EnableSchedulerLock(defaultLockAtMostFor = SchedulerLockConfig.DEFAULT_LOCK_AT_MOST_FOR,
		defaultLockAtLeastFor = SchedulerLockConfig.DEFAULT_LOCK_AT_LEAST_FOR)
public class SchedulerLockConfig {

	public static final String DEFAULT_LOCK_AT_MOST_FOR = "PT10M";

	public static final String DEFAULT_LOCK_AT_LEAST_FOR = "${app.scheduler-lock.lock-at-least-for:PT20S}";

	/** For the nightly and retention jobs, which may take longer than the default. */
	public static final String LONG_JOB_LOCK_AT_MOST_FOR = "PT1H";

	@Bean
	LockProvider lockProvider(DataSource dataSource) {
		return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
			.withJdbcTemplate(new JdbcTemplate(dataSource))
			.usingDbTime()
			.build());
	}

}
