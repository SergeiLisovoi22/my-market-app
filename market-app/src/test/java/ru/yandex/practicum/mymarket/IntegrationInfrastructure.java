package ru.yandex.practicum.mymarket;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** Shared infrastructure for all full market contexts. Real Redis, real HTTP client, deterministic payment stub. */
abstract class IntegrationInfrastructure {
    static final AtomicLong BALANCE = new AtomicLong(100_000);
    static final AtomicLong BOB_BALANCE = new AtomicLong(100_000);
    static final AtomicLong TOKEN_REQUESTS = new AtomicLong();
    static final AtomicLong AUTHORIZED_REQUESTS = new AtomicLong();
    static final AtomicBoolean AVAILABLE = new AtomicBoolean(true);
    static final AtomicLong DEBIT_REQUESTS = new AtomicLong();
    static final AtomicLong PAYMENT_API_REQUESTS = new AtomicLong();
    static final AtomicBoolean TOKEN_AVAILABLE = new AtomicBoolean(true);
    static final AtomicBoolean DELAY_NEXT_PAYMENT_RESPONSE = new AtomicBoolean(false);
    static final List<String> OPERATION_IDS = new CopyOnWriteArrayList<>();
    private static final Map<String, PaymentRecord> OPERATIONS = new HashMap<>();
    private record PaymentRecord(String account, long amount, String response) { }

    static void resetPayments() {
        synchronized (OPERATIONS) {
            OPERATIONS.clear();
            OPERATION_IDS.clear();
            BALANCE.set(100_000);
            BOB_BALANCE.set(100_000);
            AVAILABLE.set(true);
            TOKEN_AVAILABLE.set(true);
            DELAY_NEXT_PAYMENT_RESPONSE.set(false);
            DEBIT_REQUESTS.set(0);
            PAYMENT_API_REQUESTS.set(0);
        }
    }
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final class Resources {
        static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                .withExposedPorts(6379);
        static final MockWebServer PAYMENTS = new MockWebServer();
        static {
            REDIS.start();
            PAYMENTS.setDispatcher(new Dispatcher() {
                @Override public MockResponse dispatch(RecordedRequest request) {
                    if ("/token".equals(request.getPath())) {
                        if (!"POST".equals(request.getMethod())
                                || !okhttp3.Credentials.basic("market-app", "market-local-demo-secret").equals(request.getHeader("Authorization"))
                                || !request.getBody().readUtf8().contains("grant_type=client_credentials")) {
                            return new MockResponse().setResponseCode(401);
                        }
                        TOKEN_REQUESTS.incrementAndGet();
                        if (!TOKEN_AVAILABLE.get()) return json("{\"error\":\"invalid_client\"}").setResponseCode(401);
                        return json("{\"access_token\":\"test-service-token\",\"token_type\":\"Bearer\",\"expires_in\":300}");
                    }
                    PAYMENT_API_REQUESTS.incrementAndGet();
                    if (!"Bearer test-service-token".equals(request.getHeader("Authorization"))) {
                        return new MockResponse().setResponseCode(401);
                    }
                    AUTHORIZED_REQUESTS.incrementAndGet();
                    if (!AVAILABLE.get()) return new MockResponse().setResponseCode(503);
                    if ("GET".equals(request.getMethod()) && "/balance".equals(request.getRequestUrl().encodedPath())) {
                        String account = request.getRequestUrl().queryParameter("accountId");
                        if (!"alice".equals(account) && !"bob".equals(account)) return new MockResponse().setResponseCode(400);
                        return json("{\"balance\":" + ("bob".equals(account) ? BOB_BALANCE : BALANCE).get() + "}");
                    }
                    if ("POST".equals(request.getMethod()) && "/payments".equals(request.getPath())) {
                        DEBIT_REQUESTS.incrementAndGet();
                        try {
                            var body = JSON.readTree(request.getBody().readUtf8());
                            String account = body.path("accountId").asText();
                            if (!"alice".equals(account) && !"bob".equals(account)) return new MockResponse().setResponseCode(400);
                            String operationId = body.path("operationId").asText();
                            if (operationId.isBlank()) return new MockResponse().setResponseCode(400);
                            long amount = body.get("amount").longValue();
                            OPERATION_IDS.add(operationId);
                            synchronized (OPERATIONS) {
                                PaymentRecord previous = OPERATIONS.get(operationId);
                                if (previous != null) {
                                    if (!previous.account().equals(account) || previous.amount() != amount)
                                        return new MockResponse().setResponseCode(409);
                                    return json(previous.response());
                                }
                                AtomicLong balance = "bob".equals(account) ? BOB_BALANCE : BALANCE;
                                long before = balance.get();
                                boolean approved = amount <= before;
                                long remaining = approved ? before - amount : before;
                                balance.set(remaining);
                                String response = "{\"approved\":" + approved + ",\"balance\":" + remaining + "}";
                                OPERATIONS.put(operationId, new PaymentRecord(account, amount, response));
                                MockResponse result = json(response);
                                if (DELAY_NEXT_PAYMENT_RESPONSE.getAndSet(false)) {
                                    result.setBodyDelay(6, TimeUnit.SECONDS);
                                }
                                return result;
                            }
                        } catch (Exception ex) { return new MockResponse().setResponseCode(400); }
                    }
                    return new MockResponse().setResponseCode(404);
                }
            });
            try { PAYMENTS.start(); }
            catch (IOException ex) { throw new ExceptionInInitializerError(ex); }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { PAYMENTS.shutdown(); } catch (IOException ignored) { }
                REDIS.stop();
            }));
        }
    }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", Resources.REDIS::getHost);
        registry.add("spring.data.redis.port", () -> Resources.REDIS.getMappedPort(6379));
        registry.add("spring.security.oauth2.client.provider.keycloak.token-uri", () -> Resources.PAYMENTS.url("/token").toString());
        registry.add("app.payment.timeout", () -> "PT5S");
        registry.add("app.payment.base-url", () -> Resources.PAYMENTS.url("/").toString().replaceFirst("/$", ""));
    }
}
