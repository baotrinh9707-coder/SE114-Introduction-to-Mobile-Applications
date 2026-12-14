package vn.edu.uit.nearby.nearby_backend.identity.domain;

/**
 * The client a refresh token was issued to ({@code refresh_tokens.client_type});
 * admin-web sessions follow the 8 h / 30 min policy of FR-AD-01.
 */
public enum ClientType {

	ANDROID, ADMIN_WEB

}
