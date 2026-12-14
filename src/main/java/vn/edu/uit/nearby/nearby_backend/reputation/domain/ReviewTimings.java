package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.time.Duration;

/**
 * {@code review.window_days} (FR-RP-02) and {@code review.publish_delay_days} (FR-RP-04).
 */
public record ReviewTimings(Duration window, Duration publishDelay) {

}
