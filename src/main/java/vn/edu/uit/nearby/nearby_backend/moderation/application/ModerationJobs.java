package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import lombok.extern.slf4j.Slf4j;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.EvidenceImageStore;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.EvidenceImageStore.EvidenceImageRow;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.SanctionRepository;
import vn.edu.uit.nearby.nearby_backend.shared.storage.ImageStorage;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Moderation housekeeping: suspensions whose {@code ends_at} has passed become EXPIRED
 * (plan R10; identity's own job reactivates the account), and evidence photos never
 * attached are removed after {@code upload.orphan_ttl_hours} (plan D9). One row per short
 * transaction, so a repeated or overlapping run changes nothing twice.
 */
@Slf4j
@Component
public class ModerationJobs {

	static final String EVERY_5_MINUTES = "0 */5 * * * *";

	static final String HOURLY = "0 17 * * * *";

	static final String VIETNAM_ZONE = "Asia/Ho_Chi_Minh";

	static final int BATCH_SIZE = 100;

	private final SanctionRepository sanctions;

	private final SanctionService sanctionService;

	private final EvidenceImageStore images;

	private final ImageStorage storage;

	private final ModerationParameters parameters;

	private final TransactionTemplate perRow;

	private final Clock clock;

	ModerationJobs(SanctionRepository sanctions, SanctionService sanctionService, EvidenceImageStore images,
			ImageStorage storage, ModerationParameters parameters, PlatformTransactionManager transactionManager,
			Clock clock) {
		this.sanctions = sanctions;
		this.sanctionService = sanctionService;
		this.images = images;
		this.storage = storage;
		this.parameters = parameters;
		this.clock = clock;
		this.perRow = new TransactionTemplate(transactionManager);
		this.perRow.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	@Scheduled(cron = EVERY_5_MINUTES, zone = VIETNAM_ZONE)
	@SchedulerLock(name = "moderation.ModerationJobs.expireSanctions")
	public void expireSanctions() {
		expireSanctionsAt(clock.instant().truncatedTo(ChronoUnit.MILLIS));
	}

	@Scheduled(cron = HOURLY, zone = VIETNAM_ZONE)
	@SchedulerLock(name = "moderation.ModerationJobs.removeOrphanImages")
	public void removeOrphanImages() {
		removeOrphanImagesAt(clock.instant());
	}

	/**
	 * @return how many suspensions expired
	 */
	public int expireSanctionsAt(Instant now) {
		int expired = 0;
		List<UUID> due;
		do {
			due = sanctions.findIdsDueToExpire(now, PageRequest.ofSize(BATCH_SIZE));
			for (UUID sanctionId : due) {
				if (Boolean.TRUE.equals(perRow.execute(status -> sanctionService.expireIfDue(sanctionId, now)))) {
					expired++;
				}
			}
		}
		while (due.size() == BATCH_SIZE && expired > 0);
		if (expired > 0) {
			log.info("Expired {} suspensions", expired);
		}
		return expired;
	}

	/**
	 * @return how many unused evidence photos were removed
	 */
	public int removeOrphanImagesAt(Instant now) {
		List<EvidenceImageRow> orphans = images.findOrphansBefore(now.minus(parameters.orphanImageTtl()), BATCH_SIZE);
		for (EvidenceImageRow orphan : orphans) {
			storage.delete(orphan.originalKey());
			if (orphan.objectKey() != null) {
				storage.delete(orphan.objectKey());
			}
			images.delete(orphan.id());
		}
		return orphans.size();
	}

}
