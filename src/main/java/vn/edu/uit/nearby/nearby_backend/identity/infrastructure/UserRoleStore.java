package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

/**
 * {@code user_roles}: the Admin Console roles of admin accounts (FR-AD-02, ch4).
 */
@Repository
public class UserRoleStore {

	private final JdbcClient jdbc;

	UserRoleStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Set<AdminRole> rolesOf(UUID userId) {
		List<String> names = jdbc.sql("SELECT role FROM user_roles WHERE user_id = :userId")
			.param("userId", userId)
			.query(String.class)
			.list();
		EnumSet<AdminRole> roles = EnumSet.noneOf(AdminRole.class);
		names.forEach(name -> roles.add(AdminRole.valueOf(name)));
		return roles;
	}

	public Map<UUID, Set<AdminRole>> rolesOf(Collection<UUID> userIds) {
		Map<UUID, Set<AdminRole>> roles = new HashMap<>();
		if (userIds.isEmpty()) {
			return roles;
		}
		jdbc.sql("SELECT user_id, role FROM user_roles WHERE user_id IN (:userIds)")
			.param("userIds", userIds)
			.query((rs, rowNum) -> Map.entry(rs.getObject("user_id", UUID.class),
					AdminRole.valueOf(rs.getString("role"))))
			.list()
			.forEach(entry -> roles.computeIfAbsent(entry.getKey(), id -> EnumSet.noneOf(AdminRole.class))
				.add(entry.getValue()));
		return roles;
	}

	/**
	 * Keeps the grants of roles that stay, so their {@code granted_by} and
	 * {@code granted_at} still tell who gave them.
	 */
	public void replace(UUID userId, Set<AdminRole> roles, UUID grantedBy, Instant now) {
		List<String> kept = roles.stream().map(AdminRole::name).toList();
		if (kept.isEmpty()) {
			jdbc.sql("DELETE FROM user_roles WHERE user_id = :userId").param("userId", userId).update();
			return;
		}
		jdbc.sql("DELETE FROM user_roles WHERE user_id = :userId AND role NOT IN (:kept)")
			.param("userId", userId)
			.param("kept", kept)
			.update();
		for (String role : kept) {
			jdbc.sql("""
					INSERT INTO user_roles (user_id, role, granted_by, granted_at)
					VALUES (:userId, :role, :grantedBy, :grantedAt)
					ON CONFLICT (user_id, role) DO NOTHING
					""")
				.param("userId", userId)
				.param("role", role)
				.param("grantedBy", grantedBy)
				.param("grantedAt", Timestamp.from(now))
				.update();
		}
	}

	/**
	 * SUPER_ADMIN accounts that can still log in (ACTIVE), the last-SUPER_ADMIN guard of
	 * FR-AD-02. Locks their role rows so two concurrent removals cannot both pass.
	 */
	public long countActiveSuperAdmins() {
		return jdbc.sql("""
				SELECT ur.user_id FROM user_roles ur JOIN users u ON u.id = ur.user_id
				WHERE ur.role = 'SUPER_ADMIN' AND u.status = 'ACTIVE'
				FOR UPDATE OF ur
				""").query(UUID.class).list().size();
	}

}
