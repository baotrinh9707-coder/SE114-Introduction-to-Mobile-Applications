package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserSpecifications;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * W05 account search and detail (FR-MD-09).
 */
@Service
public class UserAdministrationServiceImpl implements UserAdministrationService {

	private final UserRepository users;

	public UserAdministrationServiceImpl(UserRepository users) {
		this.users = users;
	}

	@Override
	@Transactional(readOnly = true)
	public CursorPage<AdminUserView> searchUsers(UserSearchCriteria criteria) {
		int limit = CursorPage.clampLimit(criteria.limit());
		Cursor cursor = Cursor.decode(criteria.cursor()).orElse(null);
		Specification<User> matching = Specification.allOf(UserSpecifications.hasStatus(criteria.status()),
				UserSpecifications.contactOrDisplayNameContains(criteria.query()), UserSpecifications.after(cursor));
		List<AdminUserView> fetched = users
			.findBy(matching, query -> query.sortBy(UserSpecifications.NEWEST_FIRST).limit(limit + 1).all())
			.stream()
			.map(AdminUserView::of)
			.toList();
		return CursorPage.of(fetched, limit, view -> new Cursor(view.createdAt(), view.id()));
	}

	@Override
	@Transactional(readOnly = true)
	public AdminUserView getUser(UUID userId) {
		return AdminUserView.of(users.getRequired(userId));
	}

}
