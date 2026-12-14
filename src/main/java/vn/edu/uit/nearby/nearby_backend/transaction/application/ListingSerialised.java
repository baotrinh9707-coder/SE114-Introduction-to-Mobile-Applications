package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.ListingTradeLock;

/**
 * Runs a command that changes which transaction holds a listing in its own database
 * transaction under the listing's advisory lock (DEC-TX-18). When another such command
 * holds the lock, this one is refused at once with {@code 409 LISTING_ALREADY_RESERVED}:
 * FR-TX-03 "hai đề nghị được chấp nhận đồng thời: chỉ một thành công, cái còn lại 409".
 * Nothing waits while holding a database connection, so a busy listing cannot drain the
 * pool. A caller already inside a transaction (a listener, a test) waits for the lock in
 * it instead.
 */
@Component
class ListingSerialised {

	private final ListingTradeLock lock;

	private final TransactionTemplate transaction;

	ListingSerialised(ListingTradeLock lock, PlatformTransactionManager transactionManager) {
		this.lock = lock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	<T> T run(UUID listingId, Supplier<T> command) {
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			lock.lock(listingId);
			return command.get();
		}
		return transaction.execute(status -> {
			if (!lock.tryLock(listingId)) {
				throw OfferService.listingAlreadyReserved();
			}
			return command.get();
		});
	}

}
