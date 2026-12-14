package vn.edu.uit.nearby.nearby_backend.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import vn.edu.uit.nearby.nearby_backend.TestcontainersConfiguration;

/**
 * Every integration test uses this exact configuration so they share one cached Spring
 * context and one set of containers. They use the in-memory STOMP broker; the broker
 * relay has its own test with a RabbitMQ container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = { "app.websocket.relay.enabled=false",
		// Payment: a test-only AES key (not a secret) and the in-process provider
		"app.payment.aes-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "app.payment.enabled-providers=SANDBOX",
		"app.payment.default-provider=SANDBOX",
		// Admin: a test-only TOTP seed key (not a secret)
		"app.identity.admin.totp-aes-key=QURNSU4tVE9UUC1URVNULUtFWS0zMi1CWVRFUy0hISE=",
		// ShedLock: tests call jobs back to back, so a finished run must free its lock at
		// once
		"app.scheduler-lock.lock-at-least-for=PT0S" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, ProbeController.class, RecordingAccountMailer.class,
		RecordingSmsSender.class, InMemoryImageStorage.class })
public @interface IntegrationTest {

}
