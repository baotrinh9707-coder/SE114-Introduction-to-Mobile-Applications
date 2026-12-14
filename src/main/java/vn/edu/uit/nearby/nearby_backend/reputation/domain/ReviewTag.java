package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A catalogue tag (FR-RP-02, {@code review_tags}); seeded by V19, read only here.
 */
@Getter
@Entity
@Table(name = "review_tags")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReviewTag {

	@Id
	private short id;

	@Column(nullable = false, updatable = false)
	private String code;

	@Column(nullable = false)
	private String label;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private TagPolarity polarity;

	@Enumerated(EnumType.STRING)
	@Column(name = "applies_to", nullable = false)
	private TagAudience appliesTo;

	@Column(name = "sort_order", nullable = false)
	private short sortOrder;

	@Column(nullable = false)
	private boolean active;

	public ReviewTag(short id, String code, TagPolarity polarity, TagAudience appliesTo, boolean active) {
		this.id = id;
		this.code = code;
		this.label = code;
		this.polarity = polarity;
		this.appliesTo = appliesTo;
		this.sortOrder = id;
		this.active = active;
	}

	public boolean isPositive() {
		return polarity == TagPolarity.POSITIVE;
	}

}
