package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.UserTradeStats;

public interface UserTradeStatsRepository extends JpaRepository<UserTradeStats, UUID> {

	/**
	 * Plan D10 lazy baseline: two first events of one user may race; the second insert
	 * does nothing.
	 */
	@Modifying(flushAutomatically = true)
	@Query(value = """
			INSERT INTO user_trade_stats (user_id, current_score, current_tier, updated_at)
			VALUES (:userId, :score, 'NEW', :now)
			ON CONFLICT (user_id) DO NOTHING""", nativeQuery = true)
	int insertBaselineIfAbsent(@Param("userId") UUID userId, @Param("score") BigDecimal score,
			@Param("now") Instant now);

	/**
	 * Reading S13: the row serialises the recomputations of one user.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT s FROM UserTradeStats s WHERE s.userId = :userId")
	Optional<UserTradeStats> findLockedByUserId(@Param("userId") UUID userId);

	/**
	 * UC-SY-01 nightly run, keyset by user id.
	 */
	@Query("SELECT s.userId FROM UserTradeStats s WHERE s.userId > :after ORDER BY s.userId")
	List<UUID> findUserIdsAfter(@Param("after") UUID after, Pageable page);

}
