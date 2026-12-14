package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

import vn.edu.uit.nearby.nearby_backend.identity.application.IdentityParameters;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogStore;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import vn.edu.uit.nearby.nearby_backend.shared.config.SchedulerLockConfig;

/**
 * Deletes audit rows older than {@code audit.retention_months} (12, FR-AD-03,
 * {@code tab:retention}), daily at 03:15 Vietnam time. The only path allowed to delete
 * from the append-only table (plan D12); running it twice deletes nothing more.
 */
@Slf4j
@Component
public class AuditRetentionJob {

	private static final String DAILY_AT_0315 = "0 15 3 * * *";

	private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

	private final AuditLogStore auditLog;

	private final IdentityParameters parameters;

	private final Clock clock;

	public AuditRetentionJob(AuditLogStore auditLog, IdentityParameters parameters, Clock clock) {
		this.auditLog = auditLog;
		this.parameters = parameters;
		this.clock = clock;
	}

	@Transactional
	@Scheduled(cron = DAILY_AT_0315, zone = "Asia/Ho_Chi_Minh")
	@SchedulerLock(name = "identity.AuditRetentionJob.run",
			lockAtMostFor = SchedulerLockConfig.LONG_JOB_LOCK_AT_MOST_FOR)
	public void run() {
		runAt(clock.instant());
	}

	/**
	 * @return the number of rows deleted
	 */
	@Transactional
	public int runAt(Instant now) {
		Instant cutoff = now.atZone(VIETNAM).minusMonths(parameters.auditRetentionMonths()).toInstant();
		int deleted = auditLog.purgeOlderThan(cutoff);
		if (deleted > 0) {
			log.info("Deleted {} audit rows created before {}", deleted, cutoff);
		}
		return deleted;
	}

}
