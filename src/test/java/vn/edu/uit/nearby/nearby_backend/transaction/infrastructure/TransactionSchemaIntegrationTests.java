package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * V17: the CHECKs, partial unique indexes and append-only rule of the transaction tables
 * (data dictionary 4.2 module trade, integrity rules 4.3).
 */
@IntegrationTest
class TransactionSchemaIntegrationTests {

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Nested
	@DisplayName("transactions")
	class Transactions {

		@Test
		@DisplayName("a new row defaults to CASH, payment NONE, no hold, version 0")
		void defaults() {
			UUID id = insertTransaction(UUID.randomUUID(), UUID.randomUUID(), "OFFERED");

			Map<String, Object> row = jdbc.sql("""
					SELECT payment_method, payment_status, on_hold, auto_confirmed, late_cancellation, version
					FROM transactions WHERE id = :id""").param("id", id).query().singleRow();

			assertThat(row).containsEntry("payment_method", "CASH")
				.containsEntry("payment_status", "NONE")
				.containsEntry("on_hold", false)
				.containsEntry("auto_confirmed", false)
				.containsEntry("late_cancellation", false)
				.containsEntry("version", 0L);
		}

		@Test
		void enumColumnsAreChecked() {
			UUID id = insertTransaction(UUID.randomUUID(), UUID.randomUUID(), "OFFERED");

			assertThatThrownBy(() -> set(id, "status", "COUNTERED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> set(id, "origin", "AUCTION")).isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> set(id, "payment_method", "CARD"))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> set(id, "payment_status", "PAID"))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> set(id, "cancel_reason_code", "BORED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			set(id, "payment_status", "SUCCEEDED_HELD");
			set(id, "status", "WITHDRAWN");
		}

		@Test
		@DisplayName("BR-01: the seller is never the buyer; prices are never negative")
		void partiesAndPrices() {
			UUID user = UUID.randomUUID();

			assertThatThrownBy(() -> insertTransaction(UUID.randomUUID(), user, user, "OFFERED", 100_000))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(
					() -> insertTransaction(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "OFFERED", -1))
				.isInstanceOf(DataIntegrityViolationException.class);
			insertTransaction(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "OFFERED", 0);
		}

		@Test
		@DisplayName("FR-TX-10: a CANCELLED transaction carries a reason code")
		void cancelledNeedsAReason() {
			UUID id = insertTransaction(UUID.randomUUID(), UUID.randomUUID(), "ACCEPTED");

			assertThatThrownBy(() -> set(id, "status", "CANCELLED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			jdbc.sql("UPDATE transactions SET status = 'CANCELLED', cancel_reason_code = 'BUYER_DENIED' WHERE id = :id")
				.param("id", id)
				.update();
		}

		@Test
		@DisplayName("FR-TX-09: a held transaction records when the hold started")
		void holdNeedsAStart() {
			UUID id = insertTransaction(UUID.randomUUID(), UUID.randomUUID(), "ACCEPTED");

			assertThatThrownBy(
					() -> jdbc.sql("UPDATE transactions SET on_hold = true WHERE id = :id").param("id", id).update())
				.isInstanceOf(DataIntegrityViolationException.class);
			jdbc.sql("UPDATE transactions SET on_hold = true, hold_started_at = now() WHERE id = :id")
				.param("id", id)
				.update();
		}

		@Test
		@DisplayName("integrity 4.3: one open offer per (listing, buyer); a new one after the old one ends")
		void oneOpenOfferPerListingAndBuyer() {
			UUID listing = UUID.randomUUID();
			UUID buyer = UUID.randomUUID();
			UUID first = insertTransaction(listing, buyer, "OFFERED");

			assertThatThrownBy(() -> insertTransaction(listing, buyer, "OFFERED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			set(first, "status", "REJECTED");
			insertTransaction(listing, buyer, "OFFERED");
			insertTransaction(listing, UUID.randomUUID(), "OFFERED");
		}

		@Test
		@DisplayName("FR-TX-06 / BR-04: 20 parallel accepts on one listing give exactly one ACCEPTED")
		void twentyParallelAcceptsGiveOneWinner() throws Exception {
			UUID listing = UUID.randomUUID();
			List<UUID> offers = new ArrayList<>();
			for (int i = 0; i < 20; i++) {
				offers.add(insertTransaction(listing, UUID.randomUUID(), "OFFERED"));
			}
			CountDownLatch start = new CountDownLatch(1);
			ExecutorService pool = Executors.newFixedThreadPool(20);
			try {
				List<Future<Boolean>> results = new ArrayList<>();
				for (UUID offer : offers) {
					results.add(pool.submit(() -> {
						start.await();
						try {
							set(offer, "status", "ACCEPTED");
							return true;
						}
						catch (DataIntegrityViolationException ex) {
							return false;
						}
					}));
				}
				start.countDown();
				long winners = 0;
				for (Future<Boolean> result : results) {
					if (result.get(30, TimeUnit.SECONDS)) {
						winners++;
					}
				}

				assertThat(winners).isEqualTo(1);
				assertThat(jdbc.sql("SELECT count(*) FROM transactions WHERE listing_id = :l AND status = 'ACCEPTED'")
					.param("l", listing)
					.query(Long.class)
					.single()).isEqualTo(1);
			}
			finally {
				pool.shutdownNow();
			}
		}

	}

	@Nested
	@DisplayName("transaction_status_history")
	class History {

		private final UUID transaction = insertTransaction(UUID.randomUUID(), UUID.randomUUID(), "OFFERED");

		@Test
		@DisplayName("integrity 4.3: the history is append-only")
		void isAppendOnly() {
			long id = insertHistory(transaction, "OFFER", "USER", UUID.randomUUID());

			assertThatThrownBy(() -> jdbc.sql("UPDATE transaction_status_history SET reason = 'x' WHERE id = :id")
				.param("id", id)
				.update()).isInstanceOf(DataAccessException.class);
			assertThatThrownBy(
					() -> jdbc.sql("DELETE FROM transaction_status_history WHERE id = :id").param("id", id).update())
				.isInstanceOf(DataAccessException.class);
			assertThat(jdbc.sql("SELECT count(*) FROM transaction_status_history WHERE id = :id")
				.param("id", id)
				.query(Long.class)
				.single()).isOne();
		}

		@Test
		void actionAndActorAreChecked() {
			assertThatThrownBy(() -> insertHistory(transaction, "COUNTER", "USER", UUID.randomUUID()))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertHistory(transaction, "EXPIRE", "ROBOT", null))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertHistory(transaction, "ACCEPT", "USER", null))
				.isInstanceOf(DataIntegrityViolationException.class);
			insertHistory(transaction, "EXPIRE", "SYSTEM", null);
			insertHistory(transaction, "HOLD", "ADMIN", UUID.randomUUID());
		}

		@Test
		void aHistoryRowBelongsToAnExistingTransaction() {
			assertThatThrownBy(() -> insertHistory(UUID.randomUUID(), "OFFER", "USER", UUID.randomUUID()))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Nested
	@DisplayName("appointments (FR-TX-07, FR-TX-11)")
	class Appointments {

		private final UUID transaction = insertTransaction(UUID.randomUUID(), UUID.randomUUID(), "ACCEPTED");

		private final Instant meetAt = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

		@Test
		void statusIsChecked() {
			UUID id = insertAppointment(transaction, meetAt, "PROPOSED");

			assertThatThrownBy(() -> setAppointmentStatus(id, "MISSED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			setAppointmentStatus(id, "CONFIRMED");
		}

		@Test
		@DisplayName("FR-TX-11: a no-show is reported at the earliest 30 minutes after the meeting time")
		void noShowGracePeriod() {
			UUID id = insertAppointment(transaction, meetAt, "CONFIRMED");

			assertThatThrownBy(() -> reportNoShow(id, meetAt.plus(29, ChronoUnit.MINUTES)))
				.isInstanceOf(DataIntegrityViolationException.class);
			reportNoShow(id, meetAt.plus(30, ChronoUnit.MINUTES));
		}

		@Test
		@DisplayName("FR-TX-07: one live (PROPOSED or CONFIRMED) appointment per transaction")
		void oneLiveAppointment() {
			UUID first = insertAppointment(transaction, meetAt, "PROPOSED");

			assertThatThrownBy(() -> insertAppointment(transaction, meetAt, "PROPOSED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			setAppointmentStatus(first, "DECLINED");
			insertAppointment(transaction, meetAt, "PROPOSED");
		}

		@Test
		@DisplayName("FR-TX-07: a reschedule points the old proposal at the new one in one transaction")
		void rescheduleSupersedes() {
			UUID old = insertAppointment(transaction, meetAt, "PROPOSED");
			UUID replacement = UUID.randomUUID();

			transactionTemplate.executeWithoutResult(status -> {
				jdbc.sql("UPDATE appointments SET status = 'SUPERSEDED', superseded_by = :n WHERE id = :id")
					.param("n", replacement)
					.param("id", old)
					.update();
				insertAppointment(replacement, transaction, meetAt.plus(1, ChronoUnit.HOURS), "PROPOSED");
			});

			assertThat(jdbc.sql("SELECT superseded_by FROM appointments WHERE id = :id")
				.param("id", old)
				.query(UUID.class)
				.single()).isEqualTo(replacement);
		}

		@Test
		void supersededAndSupersededByGoTogether() {
			UUID id = insertAppointment(transaction, meetAt, "PROPOSED");

			assertThatThrownBy(() -> setAppointmentStatus(id, "SUPERSEDED"))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Test
	@DisplayName("tab:params: the trade and appointment parameters are seeded")
	void parametersAreSeeded() {
		Map<String, String> expected = Map.of("offer.ttl_hours", "48", "trade.sale_deny_hours", "72",
				"trade.accepted_ttl_days", "7", "trade.auto_confirm_hours", "72", "trade.late_cancel_hours", "2",
				"trade.noshow_contest_hours", "48", "appointment.reminder_minutes", "60",
				"appointment.noshow_grace_minutes", "30");

		expected.forEach((key,
				value) -> assertThat(jdbc.sql("SELECT value FROM app_parameters WHERE key = :k")
					.param("k", key)
					.query(String.class)
					.single()).as(key).isEqualTo(value));
	}

	private UUID insertTransaction(UUID listing, UUID buyer, String status) {
		return insertTransaction(listing, buyer, UUID.randomUUID(), status, 100_000);
	}

	private UUID insertTransaction(UUID listing, UUID buyer, UUID seller, String status, long price) {
		UUID id = UUID.randomUUID();
		jdbc.sql(
				"""
						INSERT INTO transactions (id, listing_id, buyer_id, seller_id, origin, status, list_price, current_price)
						VALUES (:id, :listing, :buyer, :seller, 'OFFER', :status, :price, :price)""")
			.param("id", id)
			.param("listing", listing)
			.param("buyer", buyer)
			.param("seller", seller)
			.param("status", status)
			.param("price", price)
			.update();
		return id;
	}

	private void set(UUID id, String column, String value) {
		jdbc.sql("UPDATE transactions SET " + column + " = :v WHERE id = :id")
			.param("v", value)
			.param("id", id)
			.update();
	}

	private long insertHistory(UUID transaction, String action, String actorType, UUID actor) {
		return jdbc
			.sql("""
					INSERT INTO transaction_status_history (transaction_id, from_status, to_status, action, actor_id, actor_type)
					VALUES (:t, NULL, 'OFFERED', :action, :actor, :type) RETURNING id""")
			.param("t", transaction)
			.param("action", action)
			.param("actor", actor)
			.param("type", actorType)
			.query(Long.class)
			.single();
	}

	private UUID insertAppointment(UUID transaction, Instant meetAt, String status) {
		return insertAppointment(UUID.randomUUID(), transaction, meetAt, status);
	}

	private UUID insertAppointment(UUID id, UUID transaction, Instant meetAt, String status) {
		jdbc.sql("""
				INSERT INTO appointments (id, transaction_id, proposed_by, meet_at, place_name, place_location, status)
				VALUES (:id, :t, :by, :meetAt, 'Công viên Lê Văn Tám',
				        ST_SetSRID(ST_MakePoint(106.6945, 10.7884), 4326)::geography, :status)""")
			.param("id", id)
			.param("t", transaction)
			.param("by", UUID.randomUUID())
			.param("meetAt", OffsetDateTime.ofInstant(meetAt, ZoneOffset.UTC))
			.param("status", status)
			.update();
		return id;
	}

	private void setAppointmentStatus(UUID id, String status) {
		jdbc.sql("UPDATE appointments SET status = :s WHERE id = :id").param("s", status).param("id", id).update();
	}

	private void reportNoShow(UUID id, Instant at) {
		jdbc.sql("UPDATE appointments SET status = 'NO_SHOW_REPORTED', noshow_reported_at = :at WHERE id = :id")
			.param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
			.param("id", id)
			.update();
	}

}
