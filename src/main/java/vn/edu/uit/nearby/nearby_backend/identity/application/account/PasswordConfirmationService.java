package vn.edu.uit.nearby.nearby_backend.identity.application.account;

import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.PasswordConfirmation;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

@Service
class PasswordConfirmationService implements PasswordConfirmation {

	private final UserRepository users;

	private final PasswordEncoder passwordEncoder;

	PasswordConfirmationService(UserRepository users, PasswordEncoder passwordEncoder) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
	}

	@Override
	@Transactional(readOnly = true)
	public void requireCurrentPassword(UUID userId, String password) {
		User user = users.getRequired(userId);
		if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
			throw new InvalidRequestException(ErrorCodes.CURRENT_PASSWORD_INVALID, "The password is incorrect.");
		}
	}

}
