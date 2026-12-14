@ApplicationModule(displayName = "Chat + Notify",
		allowedDependencies = { "shared", "identity", "listing", "transaction", "areaverification", "reputation",
				// Payment system messages and notifications (CH-W1, NT-W2)
				"payment",
				// Message reports, dispute transcripts, moderation notifications (CH-W2,
				// CH-W3, NT-W4)
				"moderation" })
package vn.edu.uit.nearby.nearby_backend.chat;

import org.springframework.modulith.ApplicationModule;
