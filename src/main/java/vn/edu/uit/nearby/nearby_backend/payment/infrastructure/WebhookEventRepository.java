package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

/**
 * {@code payment_webhook_events}: every callback stored as it arrived before anything is
 * applied (FR-PM-05), then its outcome written once.
 */
@Repository
public class WebhookEventRepository {

	private static final int MAX_ERROR_LENGTH = 300;

	private final JdbcClient jdbc;

	private final JsonMapper json;

	WebhookEventRepository(JdbcClient jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	public UUID insert(StoredCallback callback) {
		UUID id = UUID.randomUUID();
		jdbc.sql(
				"""
						INSERT INTO payment_webhook_events (id, provider, gateway_event_id, event_type, raw_payload, headers,
						                                    signature_valid, source_ip, received_at)
						VALUES (:id, :provider, :event, :type, :raw, CAST(:headers AS jsonb), :valid, CAST(:ip AS inet), :at)""")
			.param("id", id)
			.param("provider", callback.provider())
			.param("event", callback.gatewayEventId())
			.param("type", callback.eventType())
			.param("raw", callback.rawPayload())
			.param("headers", json.writeValueAsString(callback.headers()))
			.param("valid", callback.signatureValid())
			.param("ip", callback.sourceIp())
			.param("at", Timestamp.from(callback.receivedAt()))
			.update();
		return id;
	}

	public void recordOutcome(UUID id, @Nullable UUID paymentId, String result, @Nullable String error, Instant now) {
		jdbc.sql("""
				UPDATE payment_webhook_events
				SET payment_id = :payment, processing_result = :result, error_message = :error, processed_at = :at
				WHERE id = :id AND processing_result IS NULL""")
			.param("id", id)
			.param("payment", paymentId)
			.param("result", result)
			.param("error", error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH)))
			.param("at", Timestamp.from(now))
			.update();
	}

	/**
	 * @return the callbacks deleted, those received before {@code cutoff}
	 */
	public int deleteReceivedBefore(Instant cutoff) {
		return jdbc.sql("DELETE FROM payment_webhook_events WHERE received_at < :cutoff")
			.param("cutoff", Timestamp.from(cutoff))
			.update();
	}

	/**
	 * @param headers the headers that matter for verification, never a credential of ours
	 */
	public record StoredCallback(String provider, String gatewayEventId, String eventType, String rawPayload,
			Map<String, String> headers, boolean signatureValid, @Nullable String sourceIp, Instant receivedAt) {

	}

}
