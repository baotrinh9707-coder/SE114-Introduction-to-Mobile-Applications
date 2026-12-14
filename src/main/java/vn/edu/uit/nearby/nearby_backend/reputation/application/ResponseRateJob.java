package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import vn.edu.uit.nearby.nearby_backend.reputation.ResponseRates;
import vn.edu.uit.nearby.nearby_backend.reputation.ResponseRates.FirstMessageReplies;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ResponseRate;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ResponseRateStore;
import vn.edu.uit.nearby.nearby_backend.shared.config.SchedulerLockConfig;

/**
 * UC-SY-17 at 03:30 Vietnam time, response rate part only (FR-ID-12 needs it in R1; the
 * other FR-RP-10 figures stay R2, register RP-W5): asks Chat for the first messages of
 * the window and stores each user's rate.
 */
@Slf4j
@Component
public class ResponseRateJob {

	static final String AT_3_30_AM = "0 30 3 * * *";

	private final List<ResponseRates> sources;

	private final ResponseRateStore store;

	private final ReputationParameters parameters;

	private final Clock clock;

	ResponseRateJob(List<ResponseRates> sources, ResponseRateStore store, ReputationParameters parameters,
			Clock clock) {
		this.sources = sources;
		this.store = store;
		this.parameters = parameters;
		this.clock = clock;
	}

	@Scheduled(cron = AT_3_30_AM, zone = ReviewPublicationJob.VIETNAM_ZONE)
	@SchedulerLock(name = "reputation.ResponseRateJob.run",
			lockAtMostFor = SchedulerLockConfig.LONG_JOB_LOCK_AT_MOST_FOR)
	@Transactional
	public void run() {
		runAt(clock.instant());
	}

	/**
	 * @return how many users have a rate after the run; without a source nothing changes
	 */
	@Transactional
	public int runAt(Instant now) {
		if (sources.isEmpty()) {
			return 0;
		}
		Map<UUID, int[]> counts = new HashMap<>();
		for (ResponseRates source : sources) {
			for (FirstMessageReplies replies : source.firstMessageReplies(ResponseRate.windowStart(now),
					ResponseRate.windowEnd(now))) {
				int[] sum = counts.computeIfAbsent(replies.userId(), id -> new int[2]);
				sum[0] += replies.received();
				sum[1] += replies.answeredWithinDay();
			}
		}
		Map<UUID, BigDecimal> rates = new HashMap<>();
		counts.forEach((userId, sum) -> ResponseRate.of(sum[0], sum[1]).ifPresent(rate -> rates.put(userId, rate)));
		store.replaceAll(rates, parameters.baselineScore(), now);
		log.info("Response rates stored for {} users", rates.size());
		return rates.size();
	}

}
