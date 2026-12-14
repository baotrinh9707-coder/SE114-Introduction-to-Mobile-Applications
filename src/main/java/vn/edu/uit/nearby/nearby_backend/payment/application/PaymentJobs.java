package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.WebhookEventRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import vn.edu.uit.nearby.nearby_backend.shared.config.SchedulerLockConfig;

/**
 * The payment jobs (plan "Jobs"; ShedLock waits for X-W2, the worker role for PM-W5).
 * Each is safe to run twice: every item is locked and re-checked in its own database
 * transaction.
 */
@Component
class PaymentJobs {

	static final String EVERY_MINUTE = "0 * * * * *";

	static final String EVERY_FIVE_MINUTES = "0 */5 * * * *";

	static final String DAILY_AT_03 = "0 0 3 * * *";

	static final String VIETNAM = "Asia/Ho_Chi_Minh";

	private static final Logger log = LoggerFactory.getLogger(PaymentJobs.class);

	private final PaymentStatusQuery statusQuery;

	private final RefundService refunds;

	private final ReleaseService releases;

	private final WebhookEventRepository webhookEvents;

	private final PaymentParameters parameters;

	private final Clock clock;

	PaymentJobs(PaymentStatusQuery statusQuery, RefundService refunds, ReleaseService releases,
			WebhookEventRepository webhookEvents, PaymentParameters parameters, Clock clock) {
		this.statusQuery = statusQuery;
		this.refunds = refunds;
		this.releases = releases;
		this.webhookEvents = webhookEvents;
		this.parameters = parameters;
		this.clock = clock;
	}

	/**
	 * FR-PM-05 status query and link expiry (FP6).
	 */
	@Scheduled(cron = EVERY_MINUTE, zone = VIETNAM)
	@SchedulerLock(name = "payment.PaymentJobs.queryPendingPayments")
	void queryPendingPayments() {
		statusQuery.runAt(clock.instant());
	}

	/**
	 * FR-PM-08 retries (PD-8).
	 */
	@Scheduled(cron = EVERY_MINUTE, zone = VIETNAM)
	@SchedulerLock(name = "payment.PaymentJobs.retryRefunds")
	void retryRefunds() {
		refunds.attemptDue(clock.instant());
	}

	/**
	 * UC-SY-13: releases that waited for a dispute or an event still in the outbox.
	 */
	@Scheduled(cron = EVERY_FIVE_MINUTES, zone = VIETNAM)
	@SchedulerLock(name = "payment.PaymentJobs.releaseCompleted")
	void releaseCompleted() {
		releases.releaseDue();
	}

	/**
	 * Callbacks are kept {@code payment.webhook_retention_months} (retention table).
	 */
	@Scheduled(cron = DAILY_AT_03, zone = VIETNAM)
	@SchedulerLock(name = "payment.PaymentJobs.purgeOldCallbacks",
			lockAtMostFor = SchedulerLockConfig.LONG_JOB_LOCK_AT_MOST_FOR)
	@Transactional
	public void purgeOldCallbacks() {
		purgeOldCallbacksAt(clock.instant());
	}

	int purgeOldCallbacksAt(Instant now) {
		Instant cutoff = now.atOffset(ZoneOffset.UTC).minusMonths(parameters.webhookRetentionMonths()).toInstant();
		int deleted = webhookEvents.deleteReceivedBefore(cutoff);
		if (deleted > 0) {
			log.info("Deleted {} payment callbacks received before {}", deleted, cutoff);
		}
		return deleted;
	}

}
