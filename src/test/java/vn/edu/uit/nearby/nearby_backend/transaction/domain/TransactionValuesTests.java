package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class TransactionValuesTests {

	@Test
	void onlyTheSystemActsWithoutAnId() {
		assertThat(Actor.system().id()).isNull();
		assertThat(Actor.admin(UUID.randomUUID()).type()).isEqualTo(ActorType.ADMIN);
		assertThatThrownBy(() -> new Actor(ActorType.USER, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new Actor(ActorType.SYSTEM, UUID.randomUUID()))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void aHistoryReasonIsCutTo200Characters() {
		HistoryEntry entry = new HistoryEntry(null, TransactionStatus.OFFERED, TransactionAction.OFFER, 1L,
				Actor.system(), "x".repeat(250));

		assertThat(entry.reason()).hasSize(HistoryEntry.MAX_REASON_LENGTH);
	}

	@Test
	void openAndFinalStatuses() {
		assertThat(TransactionStatus.openStatuses()).containsExactlyInAnyOrder(TransactionStatus.OFFERED,
				TransactionStatus.ACCEPTED);
		assertThat(TransactionStatus.COMPLETED.isFinal()).isTrue();
		assertThat(TransactionStatus.ACCEPTED.isFinal()).isFalse();
	}

	@Test
	void onlyBuyerDeniedIsNotAUserReason() {
		for (CancelReason reason : CancelReason.values()) {
			assertThat(reason.isUserSelectable()).isEqualTo(reason != CancelReason.BUYER_DENIED);
		}
	}

}
