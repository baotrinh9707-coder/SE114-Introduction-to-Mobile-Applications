/**
 * Moderation (SRS 3 "Kiểm duyệt và an toàn", FR-MD-01..03, 05..07, 09): reports, the
 * report queue, sanctions and appeals, disputes and User 360. It calls the facades of the
 * modules it judges and never the reverse; identity applies and announces account
 * sanctions, chat listens to moderation's events (plan D1, D2).
 */
@ApplicationModule(displayName = "Moderation", allowedDependencies = { "shared", "identity", "areaverification",
		"listing", "transaction", "payment", "reputation" })
package vn.edu.uit.nearby.nearby_backend.moderation;

import org.springframework.modulith.ApplicationModule;
