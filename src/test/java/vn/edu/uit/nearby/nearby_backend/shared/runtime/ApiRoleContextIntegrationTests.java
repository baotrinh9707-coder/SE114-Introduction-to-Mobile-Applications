package vn.edu.uit.nearby.nearby_backend.shared.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import vn.edu.uit.nearby.nearby_backend.TestcontainersConfiguration;
import vn.edu.uit.nearby.nearby_backend.support.InMemoryImageStorage;
import vn.edu.uit.nearby.nearby_backend.support.RecordingAccountMailer;
import vn.edu.uit.nearby.nearby_backend.support.RecordingSmsSender;

/**
 * ADR-12 on the whole application: an {@code api,realtime} instance registers no
 * {@code @Scheduled} processing at all. Guards against a library that enables scheduling
 * on its own (Spring Modulith Moments did, until switched off in application.yml).
 * <p>
 * A separate Spring context (different roles), so it starts its own containers.
 */
@SpringBootTest(properties = { "app.runtime.roles=api,realtime", "app.websocket.relay.enabled=false",
		"app.payment.aes-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "app.payment.enabled-providers=SANDBOX",
		"app.payment.default-provider=SANDBOX",
		"app.identity.admin.totp-aes-key=QURNSU4tVE9UUC1URVNULUtFWS0zMi1CWVRFUy0hISE=" })
@Import({ TestcontainersConfiguration.class, RecordingAccountMailer.class, RecordingSmsSender.class,
		InMemoryImageStorage.class })
class ApiRoleContextIntegrationTests {

	@Autowired
	ApplicationContext context;

	@Test
	@DisplayName("ADR-12: an api/realtime instance runs no scheduled job")
	void noScheduling() {
		assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
	}

}
