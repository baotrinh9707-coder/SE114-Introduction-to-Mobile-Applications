package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * V20: the CHECKs, unique keys, partial unique indexes and the appeal trigger of the
 * moderation tables (data dictionary "Module moderation", tab:sm-moderation, plan R8,
 * R11, D7, D9).
 */
@IntegrationTest
class ModerationSchemaIntegrationTests {

	@Autowired
	JdbcClient jdbc;

	@Test
	@DisplayName("the report.* and appeal.* parameters of tab:params are seeded; dispute.window_days stays 7")
	void parametersAreSeeded() {
		assertThat(jdbc.sql("""
				SELECT key, value FROM app_parameters
				WHERE key LIKE 'report.%' OR key LIKE 'appeal.%' OR key = 'dispute.window_days'""")
			.query((rs, row) -> rs.getString(1) + "=" + rs.getString(2))
			.list()).containsExactlyInAnyOrder("report.max_per_day=10", "report.duplicate_window_hours=24",
					"appeal.window_days=14", "dispute.window_days=7");
	}

	@Test
	@DisplayName("the eight reason codes of the dictionary are seeded in display order, each with target types")
	void reasonCatalogueIsSeeded() {
		assertThat(jdbc
			.sql("SELECT code FROM report_reasons WHERE active AND cardinality(target_types) > 0 "
					+ "ORDER BY sort_order")
			.query(String.class)
			.list()).containsExactly("SCAM", "PROHIBITED_ITEM", "COUNTERFEIT", "FAKE_LOCATION", "HARASSMENT", "SPAM",
					"INAPPROPRIATE_CONTENT", "OTHER");
	}

	@Nested
	@DisplayName("reports")
	class Reports {

		@Test
		@DisplayName("REVIEW is a target type; an unknown one is refused (OI-07)")
		void targetTypes() {
			insertReport(UUID.randomUUID(), "REVIEW", "OPEN");

			assertThatThrownBy(() -> insertReport(UUID.randomUUID(), "PROFILE", "OPEN"))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("the reporter can never be the target user (FR-MD-01)")
		void noSelfReport() {
			UUID user = UUID.randomUUID();

			assertThatThrownBy(() -> jdbc.sql("""
					INSERT INTO reports (id, reporter_id, target_type, target_id, target_user_id, reason_id,
					                     target_snapshot)
					VALUES (:id, :user, 'USER', :target, :user, 1, '{}')""")
				.param("id", UUID.randomUUID())
				.param("user", user)
				.param("target", user.toString())
				.update()).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("at most three evidence keys")
		void atMostThreeEvidenceKeys() {
			UUID report = insertReport(UUID.randomUUID(), "LISTING", "OPEN");
			setEvidence(report, "[\"a\", \"b\", \"c\"]");

			assertThatThrownBy(() -> setEvidence(report, "[\"a\", \"b\", \"c\", \"d\"]"))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("a decided report has a decision time; an upheld one a moderator and an action")
		void decisionShape() {
			UUID report = insertReport(UUID.randomUUID(), "LISTING", "OPEN");

			assertThatThrownBy(() -> jdbc.sql("UPDATE reports SET status = 'UPHELD', handled_at = now() WHERE id = :id")
				.param("id", report)
				.update()).isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> jdbc.sql("UPDATE reports SET status = 'IN_REVIEW' WHERE id = :id")
				.param("id", report)
				.update()).isInstanceOf(DataIntegrityViolationException.class);
			jdbc.sql("UPDATE reports SET status = 'DISMISSED', handled_at = now() WHERE id = :id")
				.param("id", report)
				.update();
		}

		@Test
		@DisplayName("the penalty flag is set only on an upheld report (FR-MD-03)")
		void penaltyOnlyWhenUpheld() {
			UUID report = insertReport(UUID.randomUUID(), "LISTING", "OPEN");

			assertThatThrownBy(() -> jdbc.sql("UPDATE reports SET penalty_applied = true WHERE id = :id")
				.param("id", report)
				.update()).isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Nested
	@DisplayName("disputes")
	class Disputes {

		@Test
		@DisplayName("one open dispute per transaction; a new one once the first is withdrawn (R11)")
		void oneOpenPerTransaction() {
			UUID transaction = UUID.randomUUID();
			UUID first = insertDispute("TRANSACTION", transaction, null);

			assertThatThrownBy(() -> insertDispute("PAYMENT", transaction, null))
				.isInstanceOf(DataIntegrityViolationException.class);
			jdbc.sql("UPDATE disputes SET status = 'WITHDRAWN', withdrawn_at = now() WHERE id = :id")
				.param("id", first)
				.update();
			insertDispute("PAYMENT", transaction, null);
		}

		@Test
		@DisplayName("one open dispute per review, independent of the transaction's own dispute (R11)")
		void oneOpenPerReview() {
			UUID transaction = UUID.randomUUID();
			UUID review = UUID.randomUUID();
			insertDispute("TRANSACTION", transaction, null);
			insertDispute("REVIEW", transaction, review);

			assertThatThrownBy(() -> insertDispute("REVIEW", transaction, review))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("a REVIEW dispute needs review_id and a NO_SHOW one appointment_id")
		void typeSpecificReferences() {
			assertThatThrownBy(() -> insertDispute("REVIEW", UUID.randomUUID(), null))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertDispute("NO_SHOW", UUID.randomUUID(), null))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("the approver is neither the proposer nor a party (UC-AD-06 E2, D7)")
		void approverIsAnotherPerson() {
			UUID dispute = insertDispute("TRANSACTION", UUID.randomUUID(), null);
			UUID moderator = UUID.randomUUID();
			jdbc.sql(
					"""
							UPDATE disputes SET status = 'IN_REVIEW', assigned_to = :m, proposed_outcome = 'UPHELD',
							       proposed_actions = ARRAY['REFUND'], proposed_note = 'n', proposed_by = :m, proposed_at = now()
							WHERE id = :id""")
				.param("id", dispute)
				.param("m", moderator)
				.update();

			assertThatThrownBy(() -> approve(dispute, moderator)).isInstanceOf(DataIntegrityViolationException.class);
			approve(dispute, UUID.randomUUID());
		}

		@Test
		@DisplayName("a proposal is stored whole; an unknown action is refused")
		void proposalShape() {
			UUID dispute = insertDispute("TRANSACTION", UUID.randomUUID(), null);

			assertThatThrownBy(() -> jdbc.sql("UPDATE disputes SET proposed_outcome = 'UPHELD' WHERE id = :id")
				.param("id", dispute)
				.update()).isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> jdbc.sql("UPDATE disputes SET resolution_actions = ARRAY['PAY'] WHERE id = :id")
				.param("id", dispute)
				.update()).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("evidence of kind TEXT needs text, IMAGE an object key")
		void evidenceShape() {
			UUID dispute = insertDispute("TRANSACTION", UUID.randomUUID(), null);

			assertThatThrownBy(() -> insertEvidence(dispute, "TEXT"))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertEvidence(dispute, "IMAGE"))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Nested
	@DisplayName("sanctions and appeals")
	class SanctionsAndAppeals {

		@Test
		@DisplayName("SUSPENSION needs 1, 7 or 30 days and an end; WARNING has neither (FR-MD-05)")
		void durationRules() {
			insertSanction(UUID.randomUUID(), "SUSPENSION", 7);
			insertSanction(UUID.randomUUID(), "WARNING", null);

			assertThatThrownBy(() -> insertSanction(UUID.randomUUID(), "SUSPENSION", 3))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertSanction(UUID.randomUUID(), "SUSPENSION", null))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertSanction(UUID.randomUUID(), "WARNING", 7))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("a moderator never sanctions themself (BR-15)")
		void issuerIsNotTheUser() {
			UUID user = UUID.randomUUID();

			assertThatThrownBy(() -> jdbc.sql("""
					INSERT INTO sanctions (id, user_id, type, reason, issued_by, starts_at)
					VALUES (:id, :user, 'WARNING', 'r', :user, now())""")
				.param("id", UUID.randomUUID())
				.param("user", user)
				.update()).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("one ACTIVE suspension or ban per user; warnings may pile up (R8)")
		void oneActiveAccountSanction() {
			UUID user = UUID.randomUUID();
			insertSanction(user, "SUSPENSION", 1);
			insertSanction(user, "WARNING", null);
			insertSanction(user, "WARNING", null);

			assertThatThrownBy(() -> insertSanction(user, "PERMANENT_BAN", null))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("one appeal per sanction (FR-MD-06)")
		void oneAppealPerSanction() {
			UUID sanction = insertSanction(UUID.randomUUID(), "WARNING", null);
			insertAppeal(sanction);

			assertThatThrownBy(() -> insertAppeal(sanction)).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("the trigger refuses the sanction's issuer as reviewer (SAME_OPERATOR_FORBIDDEN)")
		void reviewerIsNotTheIssuer() {
			UUID issuer = UUID.randomUUID();
			UUID sanction = jdbc.sql("""
					INSERT INTO sanctions (id, user_id, type, reason, issued_by, starts_at)
					VALUES (:id, :user, 'WARNING', 'r', :issuer, now()) RETURNING id""")
				.param("id", UUID.randomUUID())
				.param("user", UUID.randomUUID())
				.param("issuer", issuer)
				.query(UUID.class)
				.single();
			UUID appeal = insertAppeal(sanction);

			assertThatThrownBy(() -> review(appeal, issuer)).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("SAME_OPERATOR_FORBIDDEN");
			review(appeal, UUID.randomUUID());
		}

	}

	@Test
	@DisplayName("evidence_images: only a READY image has an object key and may be attached (D9)")
	void evidenceImageShape() {
		UUID image = jdbc.sql("""
				INSERT INTO evidence_images (id, owner_id, original_key)
				VALUES (:id, :owner, 'evidence-incoming/x') RETURNING id""")
			.param("id", UUID.randomUUID())
			.param("owner", UUID.randomUUID())
			.query(UUID.class)
			.single();

		assertThatThrownBy(() -> jdbc.sql("""
				UPDATE evidence_images SET attached_to_type = 'REPORT', attached_to_id = :report WHERE id = :id""")
			.param("id", image)
			.param("report", UUID.randomUUID())
			.update()).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE evidence_images SET processing_status = 'READY' WHERE id = :id")
			.param("id", image)
			.update()).isInstanceOf(DataIntegrityViolationException.class);
	}

	private UUID insertReport(UUID reporter, String targetType, String status) {
		UUID id = UUID.randomUUID();
		jdbc.sql(
				"""
						INSERT INTO reports (id, reporter_id, target_type, target_id, target_user_id, reason_id, target_snapshot,
						                     status)
						VALUES (:id, :reporter, :type, :target, :targetUser,
						        (SELECT id FROM report_reasons WHERE code = 'OTHER'), '{"targetType": "x"}', :status)""")
			.param("id", id)
			.param("reporter", reporter)
			.param("type", targetType)
			.param("target", UUID.randomUUID().toString())
			.param("targetUser", UUID.randomUUID())
			.param("status", status)
			.update();
		return id;
	}

	private void setEvidence(UUID report, String keys) {
		jdbc.sql("UPDATE reports SET evidence_keys = CAST(:keys AS jsonb) WHERE id = :id")
			.param("id", report)
			.param("keys", keys)
			.update();
	}

	private UUID insertDispute(String type, UUID transaction, UUID review) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO disputes (id, type, transaction_id, review_id, raised_by, against_user_id, reason_code,
				                      description)
				VALUES (:id, :type, :tx, :review, :raiser, :against, 'ITEM_NOT_AS_DESCRIBED', 'd')""")
			.param("id", id)
			.param("type", type)
			.param("tx", transaction)
			.param("review", review)
			.param("raiser", UUID.randomUUID())
			.param("against", UUID.randomUUID())
			.update();
		return id;
	}

	private void approve(UUID dispute, UUID approver) {
		jdbc.sql("UPDATE disputes SET approved_by = :a, approved_at = now() WHERE id = :id")
			.param("id", dispute)
			.param("a", approver)
			.update();
	}

	private void insertEvidence(UUID dispute, String kind) {
		jdbc.sql("""
				INSERT INTO dispute_evidence (id, dispute_id, submitted_by, kind)
				VALUES (:id, :dispute, :by, :kind)""")
			.param("id", UUID.randomUUID())
			.param("dispute", dispute)
			.param("by", UUID.randomUUID())
			.param("kind", kind)
			.update();
	}

	private UUID insertSanction(UUID user, String type, Integer durationDays) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO sanctions (id, user_id, type, duration_days, reason, issued_by, starts_at, ends_at)
				VALUES (:id, :user, :type, :days, 'r', :issuer, now(),
				        CASE WHEN :type = 'SUSPENSION' THEN now() + interval '7 days' END)""")
			.param("id", id)
			.param("user", user)
			.param("type", type)
			.param("days", durationDays)
			.param("issuer", UUID.randomUUID())
			.update();
		return id;
	}

	private UUID insertAppeal(UUID sanction) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO appeals (id, sanction_id, user_id, statement)
				VALUES (:id, :sanction, :user, 'please')""")
			.param("id", id)
			.param("sanction", sanction)
			.param("user", UUID.randomUUID())
			.update();
		return id;
	}

	private void review(UUID appeal, UUID reviewer) {
		jdbc.sql("UPDATE appeals SET status = 'IN_REVIEW', reviewed_by = :r WHERE id = :id")
			.param("id", appeal)
			.param("r", reviewer)
			.update();
	}

}
