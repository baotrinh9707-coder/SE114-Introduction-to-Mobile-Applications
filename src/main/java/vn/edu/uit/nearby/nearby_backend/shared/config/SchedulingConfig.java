package vn.edu.uit.nearby.nearby_backend.shared.config;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import vn.edu.uit.nearby.nearby_backend.shared.runtime.WorkerRoleCondition;

/**
 * Scheduled jobs run only on instances with the {@code worker} runtime role (ADR-12, ch2
 * "1 bản sao worker (job lập lịch với ShedLock …)"); ShedLock still keeps two workers
 * from running the same tick ({@link SchedulerLockConfig}).
 */
@Configuration(proxyBeanMethods = false)
@Conditional(WorkerRoleCondition.class)
@EnableScheduling
public class SchedulingConfig {

}
