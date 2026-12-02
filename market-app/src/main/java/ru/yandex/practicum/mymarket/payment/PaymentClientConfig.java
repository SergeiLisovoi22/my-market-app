package ru.yandex.practicum.mymarket.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;
import ru.yandex.practicum.mymarket.payment.generated.ApiClient;
import ru.yandex.practicum.mymarket.payment.generated.api.PaymentsApi;

@Configuration
public class PaymentClientConfig {
    @Bean
    PaymentsApi paymentsApi(WebClient.Builder builder, @Value("${app.payment.base-url}") String baseUrl) {
        ApiClient client = new ApiClient(builder.build());
        client.setBasePath(baseUrl);
        return new PaymentsApi(client);
    }
}
