package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationHold;

public interface ReputationHoldRepository extends JpaRepository<ReputationHold, UUID> {

	boolean existsByTransactionIdAndReleasedAtIsNull(UUID transactionId);

}
