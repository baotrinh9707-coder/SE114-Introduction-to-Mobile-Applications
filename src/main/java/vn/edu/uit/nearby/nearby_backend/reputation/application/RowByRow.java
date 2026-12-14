package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The loop of the reputation jobs, as in the trade jobs: each due row changes in its own
 * short database transaction, a failing row is logged and left for the next run, and the
 * loop stops when a batch changes nothing, so a run repeated or overlapping changes
 * nothing twice (NFR-20, register X-W2).
 */
@Component
class RowByRow {

	static final int BATCH_SIZE = 100;

	private static final Logger log = LoggerFactory.getLogger(RowByRow.class);

	private final TransactionTemplate perRow;

	RowByRow(PlatformTransactionManager transactionManager) {
		this.perRow = new TransactionTemplate(transactionManager);
		this.perRow.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/**
	 * @param dueIds the next due ids, at most the given batch size
	 * @param changeOne true when the row changed
	 * @return how many rows changed
	 */
	int forEachDue(Function<Integer, List<UUID>> dueIds, Predicate<UUID> changeOne) {
		int changed = 0;
		while (true) {
			List<UUID> due = dueIds.apply(BATCH_SIZE);
			int changedInBatch = 0;
			for (UUID id : due) {
				if (runOne(id, changeOne)) {
					changedInBatch++;
				}
			}
			changed += changedInBatch;
			if (due.size() < BATCH_SIZE || changedInBatch == 0) {
				return changed;
			}
		}
	}

	/**
	 * @return true when the row changed; a failure is logged and counts as unchanged
	 */
	boolean runOne(UUID id, Predicate<UUID> changeOne) {
		try {
			return Boolean.TRUE.equals(perRow.execute(status -> changeOne.test(id)));
		}
		catch (RuntimeException ex) {
			log.warn("Reputation job could not process {}; it is retried on the next run", id, ex);
			return false;
		}
	}

}
