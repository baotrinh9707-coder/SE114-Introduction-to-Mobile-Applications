package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AccountDeleted;
import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentCheckInStore;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Component
public class AppointmentCheckInRetention {

	private final AppointmentCheckInStore checkIns;

	private final AppParameters parameters;

	private final Clock clock;

	AppointmentCheckInRetention(AppointmentCheckInStore checkIns, AppParameters parameters, Clock clock) {
		this.checkIns = checkIns;
		this.parameters = parameters;
		this.clock = clock;
	}

	@Transactional
	@Scheduled(cron = TradeJobs.EVERY_5_MINUTES, zone = TradeJobs.VIETNAM_ZONE)
	@SchedulerLock(name = "transaction.AppointmentCheckInRetention.purge")
	public void purge() {
		Instant now = clock.instant();
		checkIns.deleteExpired(now, now.minus(parameters.getInt("location.retention_days"), ChronoUnit.DAYS));
	}

	@ApplicationModuleListener
	void onAccountDeleted(AccountDeleted event) {
		checkIns.deleteForUser(event.userId());
	}

}
