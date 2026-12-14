package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * The actor of a transition: a user, an administrator or the system (a job or a reaction
 * to another module's event). Only the system has no id.
 */
public record Actor(ActorType type, @Nullable UUID id) {

	public Actor {
		Objects.requireNonNull(type, "type");
		if ((type == ActorType.SYSTEM) != (id == null)) {
			throw new IllegalArgumentException("Only the system acts without an id");
		}
	}

	public static Actor user(UUID id) {
		return new Actor(ActorType.USER, id);
	}

	public static Actor admin(UUID id) {
		return new Actor(ActorType.ADMIN, id);
	}

	public static Actor system() {
		return new Actor(ActorType.SYSTEM, null);
	}

}
