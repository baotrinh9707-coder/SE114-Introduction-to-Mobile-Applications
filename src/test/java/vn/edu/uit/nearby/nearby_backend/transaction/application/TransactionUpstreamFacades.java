package vn.edu.uit.nearby.nearby_backend.transaction.application;

import static org.mockito.Mockito.mock;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import vn.edu.uit.nearby.nearby_backend.areaverification.InteractionRange;
import vn.edu.uit.nearby.nearby_backend.identity.AccountStanding;
import vn.edu.uit.nearby.nearby_backend.identity.TradingGate;
import vn.edu.uit.nearby.nearby_backend.identity.UserBlocks;
import vn.edu.uit.nearby.nearby_backend.transaction.ChatPartners;

/**
 * The identity, area and chat checks Transaction asks of other modules, as mocks.
 * Listings stay real: tests insert listing rows and the real {@code ListingReservations}
 * moves them, so the listing states of {@code tab:sm-listing} are checked for real.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TransactionUpstreamFacades {

	@Bean
	@Primary
	TradingGate tradeTradingGateMock() {
		return mock(TradingGate.class);
	}

	@Bean
	@Primary
	InteractionRange tradeInteractionRangeMock() {
		return mock(InteractionRange.class);
	}

	@Bean
	@Primary
	UserBlocks tradeUserBlocksMock() {
		return mock(UserBlocks.class);
	}

	@Bean
	@Primary
	AccountStanding tradeAccountStandingMock() {
		return mock(AccountStanding.class);
	}

	@Bean
	@Primary
	ChatPartners chatPartnersMock() {
		return mock(ChatPartners.class);
	}

}
