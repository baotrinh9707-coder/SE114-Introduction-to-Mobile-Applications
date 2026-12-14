package vn.edu.uit.nearby.nearby_backend.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The Admin Console permission matrix of {@code tab:perm-admin} (FR-AD-02: "ma trận quyền
 * là mã"); one row per R1 screen group and role.
 */
class AdminRoleMatrixTests {

	@ParameterizedTest(name = "{0}: MODERATOR={1} FINANCE={2} SUPPORT={3} SUPER_ADMIN={4}")
	@DisplayName("FR-AD-02: tab:perm-admin, every R1 screen group x role")
	@CsvSource({
			// W02 dashboard: read for every role, full for SUPER_ADMIN
			"STATISTICS_READ, true, true, true, true",
			// W03 reports, W05 User 360, W06 sanctions and appeals
			"REPORTS_MANAGE, true, false, false, true", "USER_360_VIEW, true, false, false, true",
			"SANCTIONS_MANAGE, true, false, false, true",
			// W07 disputes: MODERATOR decides, FINANCE "Hành động tiền" (plan R17)
			"DISPUTES_DECIDE, true, false, false, true", "DISPUTES_APPROVE_MONEY, false, true, false, true",
			// W08 payments, refunds, payouts
			"FINANCE_OPERATE, false, true, false, true",
			// W15 audit log, W16 admin accounts
			"AUDIT_READ, false, false, false, true", "STAFF_MANAGE, false, false, false, true" })
	void matrix(AdminPermission permission, boolean moderator, boolean finance, boolean support, boolean superAdmin) {
		assertThat(AdminRole.MODERATOR.grants(permission)).isEqualTo(moderator);
		assertThat(AdminRole.FINANCE.grants(permission)).isEqualTo(finance);
		assertThat(AdminRole.SUPPORT.grants(permission)).isEqualTo(support);
		assertThat(AdminRole.SUPER_ADMIN.grants(permission)).isEqualTo(superAdmin);
	}

	@Test
	@DisplayName("plan R17: SUPER_ADMIN holds every permission")
	void superAdminHoldsEverything() {
		assertThat(AdminRole.SUPER_ADMIN.permissions()).containsExactlyInAnyOrder(AdminPermission.values());
	}

	@Test
	@DisplayName("several roles add up their permissions; no role gives none")
	void rolesAddUp() {
		assertThat(AdminRole.permissionsOf(List.of(AdminRole.MODERATOR, AdminRole.FINANCE)))
			.contains(AdminPermission.REPORTS_MANAGE, AdminPermission.FINANCE_OPERATE)
			.doesNotContain(AdminPermission.STAFF_MANAGE);
		assertThat(AdminRole.permissionsOf(Set.of())).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(AdminPermission.class)
	@DisplayName("every @PreAuthorize constant checks its permission's authority")
	void expressionsMatchThePermissions(AdminPermission permission) throws Exception {
		Field constant = AdminPermissions.class.getField(permission.name());

		assertThat(constant.get(null)).isEqualTo("hasAuthority('PERM_" + permission.name() + "')")
			.isEqualTo(AdminPermissions.expressionFor(permission));
		assertThat(permission.authority()).isEqualTo("PERM_" + permission.name());
	}

	@Test
	@DisplayName("AdminPermissions has one constant per permission, plus only the named W07 read and UI-G2 assignee "
			+ "combinations")
	void noStrayConstants() {
		List<String> constants = Arrays.stream(AdminPermissions.class.getFields())
			.filter(field -> Modifier.isStatic(field.getModifiers()))
			.map(Field::getName)
			.toList();
		List<String> expected = new ArrayList<>(Arrays.stream(AdminPermission.values()).map(Enum::name).toList());
		expected.add("DISPUTES_READ");
		expected.add("ASSIGNEES_READ");

		assertThat(constants).containsExactlyInAnyOrderElementsOf(expected);
		assertThat(AdminPermissions.DISPUTES_READ)
			.isEqualTo(AdminPermissions.DISPUTES_DECIDE + " or " + AdminPermissions.DISPUTES_APPROVE_MONEY);
		assertThat(AdminPermissions.ASSIGNEES_READ)
			.isEqualTo(AdminPermissions.REPORTS_MANAGE + " or " + AdminPermissions.DISPUTES_DECIDE);
	}

}
