package ru.yandex.practicum.mymarket.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.InMemoryReactiveOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.payment.generated.ApiClient;
import ru.yandex.practicum.mymarket.payment.generated.api.PaymentsApi;

@Configuration
public class PaymentClientConfig {
    @Bean ReactiveOAuth2AuthorizedClientService paymentAuthorizedClients(ReactiveClientRegistrationRepository registrations) {
        return new InMemoryReactiveOAuth2AuthorizedClientService(registrations);
    }

    @Bean ReactiveOAuth2AuthorizedClientManager paymentClientManager(ReactiveClientRegistrationRepository registrations,
                                                                    ReactiveOAuth2AuthorizedClientService clients) {
        var manager = new AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(ReactiveOAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return manager;
    }

    @Bean PaymentsApi paymentsApi(WebClient.Builder builder, ReactiveOAuth2AuthorizedClientManager manager,
                                  @Value("${app.payment.base-url}") String baseUrl) {
        // Dedicated client, one service identity (not the browser user's identity).
        WebClient webClient = builder.clone().filter((request, next) -> manager.authorize(
                        OAuth2AuthorizeRequest.withClientRegistrationId("payments").principal("market-service").build())
                .switchIfEmpty(Mono.error(new IllegalStateException("No OAuth2 access token")))
                .flatMap(client -> next.exchange(ClientRequest.from(request)
                        .headers(headers -> headers.setBearerAuth(client.getAccessToken().getTokenValue())).build())))
                .build();
        ApiClient client = new ApiClient(webClient);
        client.setBasePath(baseUrl);
        return new PaymentsApi(client);
    }
}
