package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Bank;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Banks;

/**
 * Loads the NAPAS bank list at startup from {@value #RESOURCE} (plan PD-6, DEC-PM-7).
 */
@Configuration(proxyBeanMethods = false)
class BankListLoader {

	static final String RESOURCE = "payment/banks.json";

	@Bean
	Banks banks(JsonMapper json) throws IOException {
		try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
			return new Banks(json.readValue(in, new TypeReference<List<Bank>>() {
			}));
		}
	}

}
