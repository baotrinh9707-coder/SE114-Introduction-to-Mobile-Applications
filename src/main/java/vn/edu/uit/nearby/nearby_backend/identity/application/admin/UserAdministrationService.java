package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.util.UUID;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * Account search for W05 (FR-MD-09). Sanctions are moderation's (plan D1); identity
 * applies them through {@code identity.AccountSanctions}.
 */
public interface UserAdministrationService {

	/**
	 * Newest accounts first.
	 */
	CursorPage<AdminUserView> searchUsers(UserSearchCriteria criteria);

	AdminUserView getUser(UUID userId);

}
