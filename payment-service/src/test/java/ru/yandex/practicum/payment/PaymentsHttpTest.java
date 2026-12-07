package ru.yandex.practicum.payment;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.payment.initial-balance=1000")
@AutoConfigureWebTestClient
class PaymentsHttpTest {
    private static final String ISSUER = "https://test-issuer.example/realms/market";
    private static final RSAKey KEY = key();
    private static final MockWebServer JWKS = new MockWebServer();
    static {
        JWKS.setDispatcher(new okhttp3.mockwebserver.Dispatcher() {
            @Override public MockResponse dispatch(okhttp3.mockwebserver.RecordedRequest request) {
                return new MockResponse().setHeader("Content-Type", "application/json")
                        .setBody(new JWKSet(KEY.toPublicJWK()).toString());
            }
        });
        try { JWKS.start(); } catch (IOException ex) { throw new ExceptionInInitializerError(ex); }
    }
    @DynamicPropertySource static void securityProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> JWKS.url("/certs").toString());
    }
    @AfterAll static void stopJwks() throws IOException { JWKS.shutdown(); }
    @Autowired WebTestClient client;

    @Test void balanceDebitDeclineAndValidationFollowContract() {
        balance("alice", 1000);
        pay("{\"operationId\":\"first\",\"accountId\":\"alice\",\"amount\":400}").expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(true).jsonPath("$.balance").isEqualTo(600);
        balance("alice", 600);
        balance("bob", 1000);
        pay("{\"operationId\":\"declined\",\"accountId\":\"alice\",\"amount\":601}").expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(false).jsonPath("$.balance").isEqualTo(600);
        pay("{\"operationId\":\"invalid\",\"accountId\":\"alice\",\"amount\":-1}").expectStatus().isBadRequest();
        pay("{}").expectStatus().isBadRequest();
        pay("{\"operationId\":\"no-account\",\"amount\":1}").expectStatus().isBadRequest();
        pay("{\"accountId\":\"alice\",\"amount\":1}").expectStatus().isBadRequest();
        balance("alice", 600);
        pay("{\"operationId\":\"second\",\"accountId\":\"alice\",\"amount\":600}").expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(true).jsonPath("$.balance").isEqualTo(0);
        balance("alice", 0);
        balance("bob", 1000);
    }

    @Test void idempotencyIsEnforcedOverHttp() {
        String original = "{\"operationId\":\"replay-test\",\"accountId\":\"replay-user\",\"amount\":700}";
        pay(original).expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(true).jsonPath("$.balance").isEqualTo(300);
        pay("{\"operationId\":\"replay-other\",\"accountId\":\"replay-user\",\"amount\":100}")
                .expectStatus().isOk();
        pay(original).expectStatus().isOk().expectBody()
                .jsonPath("$.approved").isEqualTo(true).jsonPath("$.balance").isEqualTo(300);
        pay(original.replace("700", "701")).expectStatus().isEqualTo(409);
        pay(original.replace("replay-user", "other-user")).expectStatus().isEqualTo(409);
        balance("replay-user", 200);
        balance("other-user", 1000);
    }

    @Test void deniesMissingInvalidExpiredWrongIssuerAudienceAndClientTokens() {
        String uri = "/balance?accountId=security-test";
        client.get().uri(uri).exchange().expectStatus().isUnauthorized();
        client.post().uri("/payments").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"accountId\":\"security-test\",\"amount\":1}").exchange().expectStatus().isUnauthorized();
        client.get().uri(uri).headers(h -> h.setBearerAuth("invalid")).exchange().expectStatus().isUnauthorized();
        for (String invalid : new String[]{
                token("market-app", "payment-service", ISSUER, Instant.now().minusSeconds(120), KEY),
                token("market-app", "other-service", ISSUER, Instant.now().plusSeconds(300), KEY),
                token("market-app", "payment-service", "https://wrong.example", Instant.now().plusSeconds(300), KEY),
                token("market-app", "payment-service", ISSUER, Instant.now().plusSeconds(300), key())}) {
            client.get().uri(uri).headers(h -> h.setBearerAuth(invalid)).exchange().expectStatus().isUnauthorized();
        }
        String otherClient = token("other-client", "payment-service", ISSUER, Instant.now().plusSeconds(300), KEY);
        client.get().uri(uri).headers(h -> h.setBearerAuth(otherClient)).exchange().expectStatus().isForbidden();
        balance("security-test", 1000);
    }

    private static RSAKey key() {
        try { return new RSAKeyGenerator(2048).keyID("test-key").generate(); }
        catch (JOSEException ex) { throw new IllegalStateException(ex); }
    }
    private static String token(String clientId, String audience, String issuer, Instant expiry, RSAKey signingKey) {
        try {
            var claims = new JWTClaimsSet.Builder().issuer(issuer).subject("service-account")
                    .audience(audience).claim("azp", clientId).issueTime(Date.from(Instant.now().minusSeconds(180)))
                    .expirationTime(Date.from(expiry)).build();
            var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(signingKey));
            return jwt.serialize();
        } catch (JOSEException ex) { throw new IllegalStateException(ex); }
    }
    private static String validToken() {
        return token("market-app", "payment-service", ISSUER, Instant.now().plusSeconds(300), KEY);
    }
    private WebTestClient.ResponseSpec pay(String json) {
        return client.post().uri("/payments").headers(h -> h.setBearerAuth(validToken()))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(json).exchange();
    }
    private void balance(String account, int expected) {
        client.get().uri("/balance?accountId=" + account).headers(h -> h.setBearerAuth(validToken()))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.balance").isEqualTo(expected);
    }
}
