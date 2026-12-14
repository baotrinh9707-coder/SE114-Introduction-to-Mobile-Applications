package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties;

/**
 * One adapter per provider of {@code tab:providers} built so far. An adapter without its
 * settings reports {@code isConfigured() == false} and takes nothing, so the app starts
 * without any provider account (PM-W4).
 */
@Configuration(proxyBeanMethods = false)
class PaymentGatewayConfig {

	@Bean
	VnpayGateway vnpayGateway(PaymentProperties properties, Clock clock) {
		PaymentProperties.Vnpay vnpay = properties.providers().vnpay();
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(vnpay.timeout());
		requestFactory.setReadTimeout(vnpay.timeout());
		return new VnpayGateway(vnpay, RestClient.builder().requestFactory(requestFactory).build(), clock);
	}

	@Bean
	SandboxPaymentGateway sandboxPaymentGateway(PaymentProperties properties, JsonMapper json) {
		return new SandboxPaymentGateway(properties, json);
	}

}
