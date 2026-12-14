package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.moderation.application.EvidenceImageService.UploadTicket;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportService.NewReport;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.shared.constant.StorageKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.support.InMemoryImageStorage;
import vn.edu.uit.nearby.nearby_backend.support.TestImages;

/**
 * Rows of the modules moderation judges (users, listings, transactions, reviews,
 * appointments), inserted directly: moderation reads them only through the modules'
 * facades, so how they got there does not matter.
 */
public abstract class ModerationTestSupport {

	public static final String PASSWORD = "Secret123";

	public static final long PRICE = 500_000;

	private static final String POINT = "POINT(106.7009 10.7769)";

	private static final AtomicInteger PHONE_SUFFIX = new AtomicInteger((int) (System.nanoTime() % 3_000_000));

	@Autowired
	protected JdbcClient jdbc;

	@Autowired
	protected UserRepository users;

	@Autowired
	protected PasswordEncoder passwordEncoder;

	@Autowired
	protected InMemoryImageStorage storage;

	@Autowired
	protected EvidenceImageService evidence;

	@Autowired
	protected ApplicationEventPublisher publisher;

	@Autowired
	protected TransactionTemplate transactionTemplate;

	/** A moderator id; staff need no user row for these services. */
	protected final UUID moderator = UUID.randomUUID();

	/** A second moderator, for the independent-reviewer and two-person rules. */
	protected final UUID otherModerator = UUID.randomUUID();

	protected UUID user() {
		return users.save(User.register(
				PhoneNumber.of("+8487" + String.format("%07d", PHONE_SUFFIX.incrementAndGet() % 10_000_000)),
				passwordEncoder.encode(PASSWORD), "Người dùng", Instant.now()))
			.getId();
	}

	protected UUID admin() {
		UUID id = user();
		jdbc.sql("UPDATE users SET role = 'ADMIN' WHERE id = :id").param("id", id).update();
		return id;
	}

	protected String accountStatus(UUID userId) {
		return jdbc.sql("SELECT status FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	protected UUID listing(UUID sellerId) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO listings (id, seller_id, category_id, area_id, title, condition, price, accept_offers,
				                      status, exact_location, public_location)
				VALUES (:id, :seller, (SELECT id FROM categories WHERE code = 'OTHER'), :area, 'Xe đạp', 'USED',
				        :price, TRUE, 'ACTIVE', ST_GeogFromText(:point), ST_GeogFromText(:point))""")
			.param("id", id)
			.param("seller", sellerId)
			.param("area", UUID.randomUUID())
			.param("price", PRICE)
			.param("point", POINT)
			.update();
		return id;
	}

	protected String listingStatus(UUID listingId) {
		return jdbc.sql("SELECT status FROM listings WHERE id = :id")
			.param("id", listingId)
			.query(String.class)
			.single();
	}

	protected UUID transaction(UUID buyer, UUID seller, String status) {
		UUID id = UUID.randomUUID();
		jdbc.sql(
				"""
						INSERT INTO transactions (id, listing_id, buyer_id, seller_id, origin, status, list_price, current_price,
						                          accepted_at, completed_at, cancelled_at, cancel_reason_code)
						VALUES (:id, :listing, :buyer, :seller, 'OFFER', :status, :price, :price, now(),
						        CASE WHEN :status = 'COMPLETED' THEN now() END,
						        CASE WHEN :status = 'CANCELLED' THEN now() END,
						        CASE WHEN :status = 'CANCELLED' THEN 'OTHER' END)""")
			.param("id", id)
			.param("listing", listing(seller))
			.param("buyer", buyer)
			.param("seller", seller)
			.param("status", status)
			.param("price", PRICE)
			.update();
		return id;
	}

	protected void endedAt(UUID transactionId, Instant at) {
		jdbc.sql("""
				UPDATE transactions SET completed_at = CASE WHEN status = 'COMPLETED' THEN CAST(:at AS timestamptz) END,
				                        cancelled_at = CASE WHEN status = 'CANCELLED' THEN CAST(:at AS timestamptz) END
				WHERE id = :id""").param("id", transactionId).param("at", Timestamp.from(at)).update();
	}

	protected String transactionStatus(UUID transactionId) {
		return jdbc.sql("SELECT status FROM transactions WHERE id = :id")
			.param("id", transactionId)
			.query(String.class)
			.single();
	}

	protected boolean onHold(UUID transactionId) {
		return jdbc.sql("SELECT on_hold FROM transactions WHERE id = :id")
			.param("id", transactionId)
			.query(Boolean.class)
			.single();
	}

	protected UUID publishedReview(UUID transactionId, UUID reviewer, UUID reviewee, Instant publishedAt) {
		UUID id = UUID.randomUUID();
		jdbc.sql(
				"""
						INSERT INTO reviews (id, transaction_id, reviewer_id, reviewee_id, reviewer_role, stars,
						                     would_trade_again, comment, status, transaction_completed_at, publish_at,
						                     published_at, created_at)
						VALUES (:id, :tx, :reviewer, :reviewee, 'BUYER', 1, FALSE, 'Lừa đảo', 'PUBLISHED', :at, :at, :at, :at)""")
			.param("id", id)
			.param("tx", transactionId)
			.param("reviewer", reviewer)
			.param("reviewee", reviewee)
			.param("at", Timestamp.from(publishedAt))
			.update();
		return id;
	}

	protected String reviewStatus(UUID reviewId) {
		return jdbc.sql("SELECT status FROM reviews WHERE id = :id").param("id", reviewId).query(String.class).single();
	}

	/**
	 * A CONFIRMED meeting in the past that {@code reporter} reported {@code absent} for.
	 */
	protected UUID noShowReported(UUID transactionId, UUID reporter, UUID absent) {
		UUID id = UUID.randomUUID();
		Instant meetAt = Instant.now().minus(2, ChronoUnit.HOURS);
		jdbc.sql("""
				INSERT INTO appointments (id, transaction_id, proposed_by, meet_at, place_name, status,
				                          noshow_reported_by, noshow_reported_user_id, noshow_reported_at,
				                          contest_deadline_at)
				VALUES (:id, :tx, :reporter, :meet, 'Cổng trường', 'NO_SHOW_REPORTED', :reporter, :absent,
				        :reported, :deadline)""")
			.param("id", id)
			.param("tx", transactionId)
			.param("reporter", reporter)
			.param("absent", absent)
			.param("meet", Timestamp.from(meetAt))
			.param("reported", Timestamp.from(meetAt.plus(1, ChronoUnit.HOURS)))
			.param("deadline", Timestamp.from(Instant.now().plus(47, ChronoUnit.HOURS)))
			.update();
		return id;
	}

	protected String appointmentStatus(UUID appointmentId) {
		return jdbc.sql("SELECT status FROM appointments WHERE id = :id")
			.param("id", appointmentId)
			.query(String.class)
			.single();
	}

	/**
	 * A READY evidence photo of {@code owner}: upload URL, upload, upload-complete.
	 */
	protected UUID readyImage(UUID owner) {
		UploadTicket ticket = evidence.requestUpload(owner, "image/jpeg", 2_000);
		String url = ticket.uploadUrl();
		String key = url.substring(url.indexOf(StorageKeyPrefixes.EVIDENCE_INCOMING), url.indexOf('?'));
		storage.simulateUpload(key, "image/jpeg", TestImages.jpeg(64, 48));
		evidence.completeUpload(owner, ticket.imageId());
		return ticket.imageId();
	}

	protected short reasonId(String code) {
		return jdbc.sql("SELECT id FROM report_reasons WHERE code = :code")
			.param("code", code)
			.query(Short.class)
			.single();
	}

	protected NewReport listingReport(UUID reporter, UUID listingId) {
		return new NewReport(reporter, ReportTargetType.LISTING, listingId.toString(), reasonId("SCAM"),
				"Đòi chuyển cọc trước", List.of());
	}

	protected long auditRows(String action, Object targetId) {
		return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :action AND target_id = :target")
			.param("action", action)
			.param("target", targetId.toString())
			.query(Long.class)
			.single();
	}

	/**
	 * Publishes an event inside a database transaction, the way its module does; the
	 * listeners receive it after the commit, asynchronously.
	 */
	protected void deliver(Object event) {
		transactionTemplate.executeWithoutResult(status -> publisher.publishEvent(event));
	}

}
