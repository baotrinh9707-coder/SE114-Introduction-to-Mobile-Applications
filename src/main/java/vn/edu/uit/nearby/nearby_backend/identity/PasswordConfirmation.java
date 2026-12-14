package vn.edu.uit.nearby.nearby_backend.identity;

import java.util.UUID;

/**
 * Re-authentication with the account password before a sensitive change in another
 * module, such as saving a payout account (FR-PM-02 "thay đổi cần xác thực lại").
 */
public interface PasswordConfirmation {

	/**
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException
	 * {@code CURRENT_PASSWORD_INVALID} when the password is wrong
	 */
	void requireCurrentPassword(UUID userId, String password);

}
