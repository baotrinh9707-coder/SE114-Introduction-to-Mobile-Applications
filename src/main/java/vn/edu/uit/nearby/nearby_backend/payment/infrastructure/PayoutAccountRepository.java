package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;

public interface PayoutAccountRepository extends JpaRepository<PayoutAccount, UUID> {

	@Query("SELECT a FROM PayoutAccount a WHERE a.userId = :userId AND a.active = true")
	Optional<PayoutAccount> findActiveByUserId(@Param("userId") UUID userId);

	/**
	 * The current account locked, so two saves of one user run one after the other.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT a FROM PayoutAccount a WHERE a.userId = :userId AND a.active = true")
	Optional<PayoutAccount> findLockedActiveByUserId(@Param("userId") UUID userId);

	@Query("SELECT a FROM PayoutAccount a WHERE a.userId IN :userIds AND a.active = true")
	List<PayoutAccount> findActiveByUserIds(@Param("userIds") Collection<UUID> userIds);

	default Map<UUID, PayoutAccount> activeByUser(Collection<UUID> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		return findActiveByUserIds(userIds).stream()
			.collect(Collectors.toMap(PayoutAccount::getUserId, Function.identity()));
	}

	/**
	 * R6 (retention table): a deleted account's payout accounts are deactivated and their
	 * numbers shredded; the rows stay because payments refer to them.
	 */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query(value = """
			UPDATE payout_accounts
			SET active = false, account_number_enc = decode('', 'hex'), account_holder_name = 'DA XOA',
			    updated_at = now(), version = version + 1
			WHERE user_id = :userId""", nativeQuery = true)
	int shredAllOf(@Param("userId") UUID userId);

}
