package ru.yandex.practicum.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.payment.initial-balance=1000")
@AutoConfigureWebTestClient
class PaymentsHttpTest {
    @Autowired WebTestClient client;
    @Test void balanceDebitDeclineAndValidationFollowContract() {
        balance(1000);
        pay("{\"amount\":400}").expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(true).jsonPath("$.balance").isEqualTo(600);
        balance(600);
        pay("{\"amount\":601}").expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(false).jsonPath("$.balance").isEqualTo(600);
        pay("{\"amount\":-1}").expectStatus().isBadRequest();
        pay("{}").expectStatus().isBadRequest();
        balance(600);
        pay("{\"amount\":600}").expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(true).jsonPath("$.balance").isEqualTo(0);
        balance(0);
    }
    private WebTestClient.ResponseSpec pay(String json) {
        return client.post().uri("/payments").contentType(MediaType.APPLICATION_JSON).bodyValue(json).exchange();
    }
    private void balance(int expected) {
        client.get().uri("/balance").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.balance").isEqualTo(expected);
    }
}
