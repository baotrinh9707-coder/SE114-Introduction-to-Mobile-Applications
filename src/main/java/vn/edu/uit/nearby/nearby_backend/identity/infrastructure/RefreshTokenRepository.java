package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import vn.edu.uit.nearby.nearby_backend.identity.domain.ClientType;
import vn.edu.uit.nearby.nearby_backend.identity.domain.RevokeReason;
import vn.edu.uit.nearby.nearby_backend.identity.domain.StoredRefreshToken;

public interface RefreshTokenRepository extends JpaRepository<StoredRefreshToken, UUID> {

	Optional<StoredRefreshToken> findByTokenHash(String tokenHash);

	/**
	 * Conditional update so two concurrent refreshes with the same token cannot both win.
	 * @return 1 when this call revoked the token, 0 when it was already revoked
	 */
	@Modifying
	@Query("""
			update StoredRefreshToken t set t.revokedAt = :now, t.revokeReason = :reason
			where t.id = :id and t.revokedAt is null""")
	int revokeIfActive(UUID id, Instant now, RevokeReason reason);

	@Modifying
	@Query("""
			update StoredRefreshToken t set t.revokedAt = :now, t.revokeReason = :reason
			where t.familyId = :familyId and t.revokedAt is null""")
	int revokeFamily(UUID familyId, Instant now, RevokeReason reason);

	@Modifying
	@Query("""
			update StoredRefreshToken t set t.revokedAt = :now, t.revokeReason = :reason
			where t.userId = :userId and t.revokedAt is null""")
	int revokeAllOfUser(UUID userId, Instant now, RevokeReason reason);

	@Modifying
	@Query("""
			update StoredRefreshToken t set t.revokedAt = :now, t.revokeReason = :reason
			where t.userId = :userId and t.familyId <> :keptFamilyId and t.revokedAt is null""")
	int revokeOtherFamilies(UUID userId, UUID keptFamilyId, Instant now, RevokeReason reason);

	/**
	 * The login time of a session: its first token (FR-AD-01 8 h limit).
	 */
	@Query("select min(t.createdAt) from StoredRefreshToken t where t.familyId = :familyId")
	Instant familyStartedAt(UUID familyId);

	@Query("""
			select distinct t.familyId from StoredRefreshToken t
			where t.userId = :userId and t.clientType = :clientType and t.revokedAt is null""")
	List<UUID> activeFamiliesOf(UUID userId, ClientType clientType);

	@Modifying
	@Query("""
			update StoredRefreshToken t set t.revokedAt = :now, t.revokeReason = :reason
			where t.userId = :userId and t.clientType = :clientType and t.revokedAt is null""")
	int revokeAllOfUserAndClient(UUID userId, ClientType clientType, Instant now, RevokeReason reason);

	@Modifying
	@Query("delete from StoredRefreshToken t where t.expiresAt < :cutoff")
	int deleteExpiredBefore(Instant cutoff);

}
