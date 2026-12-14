package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.TriggerType;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.UserTradeStatsRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import vn.edu.uit.nearby.nearby_backend.shared.config.SchedulerLockConfig;

/**
 * UC-SY-01 at 03:00 Vietnam time (FR-RP-09, ADR-06): every user with a stats row is
 * recomputed; a snapshot is written only when a visible value changed (plan D8), so a
 * second run at the same instant writes nothing.
 */
@Component
public class NightlyRecomputeJob {

	static final String AT_3_AM = "0 0 3 * * *";

	/**
	 * The smallest uuid in PostgreSQL's unsigned byte order.
	 */
	private static final UUID BEFORE_ALL = new UUID(0, 0);

	private final UserTradeStatsRepository stats;

	private final ReputationRecomputer recomputer;

	private final RowByRow rows;

	private final Clock clock;

	NightlyRecomputeJob(UserTradeStatsRepository stats, ReputationRecomputer recomputer, RowByRow rows, Clock clock) {
		this.stats = stats;
		this.recomputer = recomputer;
		this.rows = rows;
		this.clock = clock;
	}

	@Scheduled(cron = AT_3_AM, zone = ReviewPublicationJob.VIETNAM_ZONE)
	@SchedulerLock(name = "reputation.NightlyRecomputeJob.run",
			lockAtMostFor = SchedulerLockConfig.LONG_JOB_LOCK_AT_MOST_FOR)
	@Transactional
	public void run() {
		runAt(clock.instant());
	}

	/**
	 * @return how many users got a new snapshot
	 */
	public int runAt(Instant now) {
		int changed = 0;
		UUID after = BEFORE_ALL;
		while (true) {
			List<UUID> users = stats.findUserIdsAfter(after, PageRequest.of(0, RowByRow.BATCH_SIZE));
			for (UUID userId : users) {
				if (rows.runOne(userId, id -> recomputer.recompute(id, TriggerType.NIGHTLY, null, now).isPresent())) {
					changed++;
				}
			}
			if (users.size() < RowByRow.BATCH_SIZE) {
				return changed;
			}
			after = users.getLast();
		}
	}

}
