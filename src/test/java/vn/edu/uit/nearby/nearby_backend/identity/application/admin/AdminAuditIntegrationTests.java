package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogFilter;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * The public {@link AdminAudit} facade (FR-AD-03, plan D3) and the W15 search (UC-AD-16).
 */
@IntegrationTest
class AdminAuditIntegrationTests {

	@Autowired
	AdminAudit adminAudit;

	@Autowired
	AdminAuditService auditService;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Autowired
	UserRepository users;

	@Autowired
	UserRoleStore userRoles;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Test
	@DisplayName("FR-AD-03: recording outside a transaction is refused (MANDATORY), so no action goes unaudited")
	void recordingNeedsTheCallersTransaction() {
		assertThatThrownBy(() -> adminAudit.record(AuditRecord.of(null, "TEST_ACTION", "TEST", "1")))
			.isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	@DisplayName("FR-AD-03: the row joins the admin action's transaction and rolls back with it")
	void rowRollsBackWithTheAction() {
		String targetId = UUID.randomUUID().toString();

		assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
			adminAudit.record(AuditRecord.of(null, "TEST_ACTION", "TEST", targetId));
			throw new IllegalStateException("the admin action failed");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(search(new AuditLogFilter(null, null, "TEST", targetId, null, null)).items()).isEmpty();
	}

	@Test
	@DisplayName("FR-AD-03: one row with actor, roles at the time, action, target, before/after and reason")
	void rowCarriesTheDictionaryFields() {
		User admin = adminWith(AdminRole.MODERATOR, AdminRole.FINANCE);
		String targetId = UUID.randomUUID().toString();

		transactionTemplate.executeWithoutResult(
				status -> adminAudit.record(AuditRecord.of(admin.getId(), "REFUND_APPROVED", "REFUND", targetId)
					.withBefore(Map.of("status", "REFUND_FAILED"))
					.withAfter(Map.of("status", "REFUND_PENDING"))
					.withReason("Gateway is back")));

		assertThat(search(new AuditLogFilter(null, null, "REFUND", targetId, null, null)).items()).singleElement()
			.satisfies(entry -> {
				assertThat(entry.actorId()).isEqualTo(admin.getId());
				assertThat(entry.actorRoles()).isEqualTo("FINANCE,MODERATOR");
				assertThat(entry.action()).isEqualTo("REFUND_APPROVED");
				assertThat(entry.before()).containsEntry("status", "REFUND_FAILED");
				assertThat(entry.after()).containsEntry("status", "REFUND_PENDING");
				assertThat(entry.reason()).isEqualTo("Gateway is back");
				assertThat(entry.ip()).isNull();
			});
	}

	@Test
	@DisplayName("UC-AD-16: search by actor, action and time range pages newest first")
	void searchFiltersAndPages() {
		User admin = adminWith(AdminRole.SUPER_ADMIN);
		for (int i = 0; i < 3; i++) {
			String targetId = "T" + i;
			transactionTemplate.executeWithoutResult(
					status -> adminAudit.record(AuditRecord.of(admin.getId(), "PAGED_ACTION", "TEST", targetId)));
		}
		transactionTemplate.executeWithoutResult(
				status -> adminAudit.record(AuditRecord.of(admin.getId(), "OTHER_ACTION", "TEST", "X")));
		AuditLogFilter filter = new AuditLogFilter(admin.getId(), "PAGED_ACTION", null, null,
				Instant.now().minusSeconds(60), Instant.now().plusSeconds(60));

		CursorPage<AuditEntryView> first = auditService.search(filter, null, 2);
		CursorPage<AuditEntryView> second = auditService.search(filter, first.nextCursor(), 2);

		assertThat(first.items()).extracting(AuditEntryView::targetId).containsExactly("T2", "T1");
		assertThat(first.hasMore()).isTrue();
		assertThat(second.items()).extracting(AuditEntryView::targetId).containsExactly("T0");
		assertThat(second.hasMore()).isFalse();
		assertThat(auditService
			.search(new AuditLogFilter(admin.getId(), null, null, null, null, Instant.now().minusSeconds(3600)), null,
					10)
			.items()).isEmpty();
	}

	private CursorPage<AuditEntryView> search(AuditLogFilter filter) {
		return auditService.search(filter, null, 20);
	}

	private User adminWith(AdminRole... roles) {
		User admin = users
			.saveAndFlush(User.administrator(EmailAddress.of("audit-" + UUID.randomUUID() + "@example.com"),
					passwordEncoder.encode("Secret123"), "Audit Admin", Instant.now()));
		transactionTemplate.executeWithoutResult(
				status -> userRoles.replace(admin.getId(), Set.of(roles), admin.getId(), Instant.now()));
		return admin;
	}

}
