package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;

import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.UserFixtures;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

@ExtendWith(MockitoExtension.class)
class UserAdministrationServiceImplTests {

	@Mock
	UserRepository users;

	private UserAdministrationServiceImpl administration;

	@BeforeEach
	void createService() {
		administration = new UserAdministrationServiceImpl(users);
	}

	@Test
	void singleUserIsReturnedAsAnAdminView() {
		User user = givenUser(UserFixtures.userWithUnverifiedEmail());

		AdminUserView view = administration.getUser(user.getId());

		assertThat(view.id()).isEqualTo(user.getId());
		assertThat(view.phone()).isEqualTo(UserFixtures.PHONE);
		assertThat(view.phoneVerified()).isTrue();
		assertThat(view.email()).isEqualTo(UserFixtures.EMAIL);
		assertThat(view.emailVerified()).isFalse();
	}

	@Test
	void searchReturnsOnePageAndACursorWhenMoreRowsExist() {
		List<User> fetched = List.of(UserFixtures.activeUser("0911111111"), UserFixtures.activeUser("0922222222"),
				UserFixtures.activeUser("0933333333"));
		givenSearchReturns(fetched);

		CursorPage<AdminUserView> page = administration
			.searchUsers(new UserSearchCriteria("example", AccountStatus.ACTIVE, null, 2));

		assertThat(page.items()).extracting(AdminUserView::phone).containsExactly("+84911111111", "+84922222222");
		assertThat(page.hasMore()).isTrue();
		assertThat(CursorPage.Cursor.decode(page.nextCursor()))
			.contains(new CursorPage.Cursor(fetched.get(1).getCreatedAt(), fetched.get(1).getId()));
	}

	@Test
	void lastPageHasNoCursor() {
		givenSearchReturns(List.of(UserFixtures.activeUser()));

		CursorPage<AdminUserView> page = administration.searchUsers(new UserSearchCriteria(null, null, null, null));

		assertThat(page.items()).hasSize(1);
		assertThat(page.hasMore()).isFalse();
		assertThat(page.nextCursor()).isNull();
	}

	@SuppressWarnings("unchecked")
	private void givenSearchReturns(List<User> fetched) {
		doReturn(fetched).when(users).findBy(any(Specification.class), any(Function.class));
	}

	private User givenUser(User user) {
		when(users.getRequired(user.getId())).thenReturn(user);
		return user;
	}

}
