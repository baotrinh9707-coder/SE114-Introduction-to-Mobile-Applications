package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.moderation.AppealDecided;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeOpened;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeResolved;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeWithdrawn;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportDismissed;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportUpheld;
import vn.edu.uit.nearby.nearby_backend.moderation.SanctionIssued;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * NT-W4 (FR-NT-01, moderation plan R3, R7): who is told what about reports, sanctions,
 * appeals and disputes, and that nothing sent to a reported user names the reporter.
 */
class ModerationNotificationsTests {

	private static final Instant AT = Instant.parse("2026-12-06T03:00:00Z");

	private final UUID reporter = UUID.randomUUID();

	private final UUID target = UUID.randomUUID();

	private final UUID tx = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final NotificationService service = mock(NotificationService.class);

	private final TradeContext context = mock(TradeContext.class);

	private final ModerationNotifications notifications = new ModerationNotifications(service, context);

	@BeforeEach
	void aTrade() {
		UUID listing = UUID.randomUUID();
		when(context.transaction(tx)).thenReturn(Optional.of(new TransactionSnapshot(tx, listing, buyer, seller,
				"ACCEPTED", 500_000, 500_000, "CASH", "NONE", true, 3)));
		when(context.listingTitle(listing)).thenReturn("Xe đạp");
	}

	private List<Request> sent(int count) {
		ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
		verify(service, times(count)).notify(captor.capture());
		return captor.getAllValues();
	}

	@Test
	@DisplayName("FR-MD-02: the reporter learns the result; the reported user gets nothing about the report (R3)")
	void reportResultGoesToTheReporterOnly() {
		UUID report = UUID.randomUUID();
		notifications.onReportUpheld(new ReportUpheld(report, reporter, "LISTING", target, "REMOVE_LISTING", AT));

		Request request = sent(1).getFirst();
		assertThat(request.recipientId()).isEqualTo(reporter);
		assertThat(request.type()).isEqualTo(NotificationType.REPORT_RESULT);
		assertThat(request.arguments()).containsEntry("outcome", ModerationNotifications.UPHELD_OUTCOME);
	}

	@Test
	@DisplayName("a system dismissal (target deleted, R6) tells the reporter the content is gone")
	void systemDismissal() {
		notifications.onReportDismissed(new ReportDismissed(UUID.randomUUID(), reporter, "LISTING", true, AT));
		notifications.onReportDismissed(new ReportDismissed(UUID.randomUUID(), reporter, "USER", false, AT));

		List<Request> requests = sent(2);
		assertThat(requests.getFirst().arguments()).containsEntry("outcome",
				ModerationNotifications.TARGET_GONE_OUTCOME);
		assertThat(requests.getLast().arguments()).containsEntry("outcome", ModerationNotifications.DISMISSED_OUTCOME);
	}

	@Test
	@DisplayName("R7: a WARNING is notified with its reason and never names the reporter; a suspension is not "
			+ "(the user cannot sign in, A36 shows it)")
	void warnings() {
		notifications
			.onSanctionIssued(new SanctionIssued(UUID.randomUUID(), target, "WARNING", "Ngôn từ thô tục", null, AT));
		notifications.onSanctionIssued(
				new SanctionIssued(UUID.randomUUID(), target, "SUSPENSION", "Spam", AT.plusSeconds(86_400), AT));

		Request request = sent(1).getFirst();
		assertThat(request.recipientId()).isEqualTo(target);
		assertThat(request.type()).isEqualTo(NotificationType.SANCTION_WARNING);
		assertThat(request.arguments()).containsEntry("reason", "Ngôn từ thô tục")
			.doesNotContainValue(reporter.toString());
	}

	@Test
	@DisplayName("FR-MD-06: the appellant learns whether the sanction was lifted")
	void appealResult() {
		notifications.onAppealDecided(new AppealDecided(UUID.randomUUID(), UUID.randomUUID(), target, "SANCTION_LIFTED",
				"Đủ bằng chứng", AT));

		Request request = sent(1).getFirst();
		assertThat(request.type()).isEqualTo(NotificationType.APPEAL_RESULT);
		assertThat(request.arguments()).containsEntry("outcome", ModerationNotifications.LIFTED_OUTCOME);
	}

	@Test
	@DisplayName("disputes: opened and withdrawn tell the other party; resolved tells both, opening the dispute")
	void disputeSteps() {
		UUID dispute = UUID.randomUUID();
		notifications.onDisputeOpened(new DisputeOpened(dispute, "TRANSACTION", tx, buyer, seller, AT));
		notifications.onDisputeWithdrawn(new DisputeWithdrawn(dispute, "TRANSACTION", tx, buyer, seller, AT));
		notifications.onDisputeResolved(new DisputeResolved(dispute, "TRANSACTION", tx, buyer, seller, "UPHELD",
				List.of("REFUND"), "Đúng", AT));

		List<Request> requests = sent(4);
		assertThat(requests).extracting(Request::recipientId).containsExactly(seller, seller, buyer, seller);
		assertThat(requests).allSatisfy(request -> {
			assertThat(request.type()).isEqualTo(NotificationType.DISPUTE_UPDATE);
			assertThat(request.targetId()).isEqualTo(dispute.toString());
			assertThat(request.arguments()).containsEntry("listing", "Xe đạp");
		});
		assertThat(requests.get(2).sourceEventId()).isNotEqualTo(requests.get(3).sourceEventId());
	}

	@Test
	@DisplayName("FR-NT-04: a replayed event has the same source id, so nothing is created twice")
	void replay() {
		ReportUpheld event = new ReportUpheld(UUID.randomUUID(), reporter, "USER", target, "WARN", AT);
		notifications.onReportUpheld(event);
		notifications.onReportUpheld(event);

		List<Request> requests = sent(2);
		assertThat(requests.getFirst().sourceEventId()).isEqualTo(requests.getLast().sourceEventId());
	}

	@Test
	@DisplayName("an unknown trade still notifies, naming it \"giao dịch\"")
	void unknownTrade() {
		UUID otherTx = UUID.randomUUID();
		when(context.transaction(any())).thenReturn(Optional.empty());

		notifications.onDisputeOpened(new DisputeOpened(UUID.randomUUID(), "PAYMENT", otherTx, buyer, seller, AT));

		assertThat(sent(1).getFirst().arguments()).containsEntry("listing", "giao dịch");
	}

}
