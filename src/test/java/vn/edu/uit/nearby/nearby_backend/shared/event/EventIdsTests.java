package vn.edu.uit.nearby.nearby_backend.shared.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EventIdsTests {

	private static final UUID DNS_NAMESPACE = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");

	@Test
	@DisplayName("the name-based algorithm matches the known RFC 4122 vector for python.org")
	void followsRfc4122Version5() {
		assertThat(EventIds.nameBased(DNS_NAMESPACE, "python.org"))
			.isEqualTo(UUID.fromString("886313e1-3b8a-5372-9b90-0c9aee199e5d"));
	}

	@Test
	@DisplayName("FR-RP-09: the same event gives the same id; another event another id")
	void sameEventSameId() {
		UUID transaction = UUID.randomUUID();

		assertThat(EventIds.of("TransactionCompleted", transaction))
			.isEqualTo(EventIds.of("TransactionCompleted", transaction))
			.isNotEqualTo(EventIds.of("NoShowConfirmed", transaction));
		assertThat(EventIds.of("E", transaction).version()).isEqualTo(5);
	}

}
