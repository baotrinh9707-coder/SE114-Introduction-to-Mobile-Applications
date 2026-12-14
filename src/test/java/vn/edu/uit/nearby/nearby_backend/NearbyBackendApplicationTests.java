package vn.edu.uit.nearby.nearby_backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

@IntegrationTest
class NearbyBackendApplicationTests {

	private static final int DATA_DESIGN_TABLES = 27;

	private static final int OUTBOX_TABLES = 1;

	/** chat_images is not in the data dictionary (plan DEC-CH-8). */
	private static final int EXTRA_TABLES = 1;

	/** V19: review_tags, review_tag_selections, user_trade_stats of the dictionary. */
	private static final int REPUTATION_DICTIONARY_TABLES = 3;

	/** V19: reputation_penalties and reputation_holds (reputation plan D2, S14). */
	private static final int REPUTATION_EXTRA_TABLES = 2;

	/**
	 * V18: payout_accounts, payments, ledger_entries, refunds, payouts,
	 * payment_webhook_events.
	 */
	private static final int PAYMENT_TABLES = 6;

	/**
	 * Moderation, V20: dispute_evidence, sanctions, appeals of the dictionary
	 * (report_reasons, reports and disputes are rebuilt and already counted in
	 * {@link #DATA_DESIGN_TABLES}).
	 */
	private static final int MODERATION_DICTIONARY_TABLES = 3;

	/** Moderation, V20: evidence_images (plan D9). */
	private static final int MODERATION_EXTRA_TABLES = 1;

	// Admin: V21 user_roles of the dictionary and user_activity_days (plan D13)

	private static final int ADMIN_DICTIONARY_TABLES = 1;

	private static final int ADMIN_EXTRA_TABLES = 1;

	// End of Admin block

	/** V22: ShedLock (NFR-20, register X-W2); not in the data dictionary. */
	private static final int PLATFORM_TABLES = 1;

	/** V24: appointment_check_ins and appointment_check_in_nonces (W09-A/C). */
	private static final int APPOINTMENT_CHECK_IN_TABLES = 2;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void migrationsCreateEveryTableOfTheDataDesignPlusTheOutbox() {
		Integer tableCount = jdbc.queryForObject("""
				SELECT count(*) FROM information_schema.tables
				WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
				  AND table_name NOT IN ('flyway_schema_history', 'spatial_ref_sys')
				""", Integer.class);

		assertThat(tableCount)
			.isEqualTo(DATA_DESIGN_TABLES + OUTBOX_TABLES + EXTRA_TABLES + REPUTATION_DICTIONARY_TABLES
					+ REPUTATION_EXTRA_TABLES + PAYMENT_TABLES + MODERATION_DICTIONARY_TABLES + MODERATION_EXTRA_TABLES
					+ ADMIN_DICTIONARY_TABLES + ADMIN_EXTRA_TABLES + PLATFORM_TABLES + APPOINTMENT_CHECK_IN_TABLES);
	}

	@Test
	void postgisExtensionIsInstalled() {
		assertThat(jdbc.queryForObject("SELECT postgis_version()", String.class)).isNotBlank();
	}

	@Test
	void openOfferIsUniquePerListingAndBuyer() {
		Integer uniqueIndexes = jdbc.queryForObject("""
				SELECT count(*) FROM pg_indexes
				WHERE indexname = 'transactions_open_offer_uq' AND indexdef LIKE '%WHERE%'
				""", Integer.class);

		assertThat(uniqueIndexes).isOne();
	}

}
