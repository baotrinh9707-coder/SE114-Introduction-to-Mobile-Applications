package vn.edu.uit.nearby.nearby_backend.reputation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * SPI for the response rate of FR-ID-12 / FR-RP-10 ("tin đầu tiên được trả lời trong 24
 * giờ trong 30 ngày"; dictionary {@code user_trade_stats.response_rate}). Chat owns the
 * messages and implements it; Reputation stores the rate (chat may depend on reputation,
 * not the reverse). Without an implementation no rate is computed and profiles show "—".
 */
public interface ResponseRates {

	/**
	 * For every user who received the first message of a conversation sent in
	 * {@code [from, to)}: how many such first messages there were and how many the user
	 * answered within 24 hours. System messages never count. Users without such a message
	 * are left out.
	 */
	List<FirstMessageReplies> firstMessageReplies(Instant from, Instant to);

	/**
	 * @param received first messages of conversations sent to the user in the range
	 * @param answeredWithinDay those the user answered within 24 hours
	 */
	record FirstMessageReplies(UUID userId, int received, int answeredWithinDay) {
	}

}
