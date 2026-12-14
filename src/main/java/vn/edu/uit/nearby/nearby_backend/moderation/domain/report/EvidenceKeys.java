package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * The storage keys of at most three evidence photos of a report (FR-MD-01,
 * {@code reports.evidence_keys}). Keys are issued by the evidence upload (plan D9) and
 * use only letters, digits, {@code / . _ -}, so the JSON array needs no escaping.
 */
public record EvidenceKeys(List<String> keys) {

	public static final int MAX_IMAGES = 3;

	private static final Pattern KEY = Pattern.compile("[A-Za-z0-9/._-]{1,200}");

	private static final String FIELD = "evidenceKeys";

	public EvidenceKeys {
		keys = List.copyOf(keys);
		if (keys.size() > MAX_IMAGES) {
			throw InvalidRequestException.invalidField(FIELD, "at most " + MAX_IMAGES + " images");
		}
		if (!keys.stream().allMatch(key -> KEY.matcher(key).matches())) {
			throw InvalidRequestException.invalidField(FIELD, "contains an unknown image key");
		}
	}

	public static EvidenceKeys none() {
		return new EvidenceKeys(List.of());
	}

	public static EvidenceKeys fromJson(@Nullable String json) {
		if (json == null) {
			return none();
		}
		String items = json.strip().replaceFirst("^\\[", "").replaceFirst("]$", "").strip();
		if (items.isEmpty()) {
			return none();
		}
		return new EvidenceKeys(Arrays.stream(items.split(",")).map(item -> item.strip().replace("\"", "")).toList());
	}

	public String toJson() {
		return keys.stream().map(key -> '"' + key + '"').collect(Collectors.joining(",", "[", "]"));
	}

}
