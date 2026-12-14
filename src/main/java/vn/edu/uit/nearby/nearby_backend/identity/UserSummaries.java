package vn.edu.uit.nearby.nearby_backend.identity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Display names and avatars of many users in one query, for the conversation list (A17)
 * and the Admin Console lists (UI-G3, BG-1) where one call per row would be slow (plan
 * DEC-CH-9).
 */
public interface UserSummaries {

	/**
	 * @return the summaries by user id; unknown ids are absent
	 */
	Map<UUID, UserSummary> summariesOf(Collection<UUID> userIds);

	/**
	 * The display names of a page of rows in one query; null ids (a system actor) are
	 * skipped, unknown ids are absent and a deleted account is "Người dùng đã xoá" (see
	 * {@link UserSummary#displayName()}).
	 */
	default Map<UUID, String> displayNamesOf(Collection<UUID> userIds) {
		Set<UUID> ids = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
		if (ids.isEmpty()) {
			return Map.of();
		}
		Map<UUID, String> names = new HashMap<>();
		summariesOf(ids).forEach((id, summary) -> names.put(id, summary.displayName()));
		return names;
	}

}
