package vn.edu.uit.nearby.nearby_backend.identity.application.profile;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.identity.ReputationSummary;

public record PublicProfile(UUID id, String displayName, @Nullable String avatarUrl, boolean phoneVerified,
		Instant joinedAt, boolean deleted, @Nullable String localityName, ReputationSummary reputation) {

}
