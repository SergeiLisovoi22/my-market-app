package ru.yandex.practicum.mymarket;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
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
    static final AtomicBoolean AVAILABLE = new AtomicBoolean(true);
    static final AtomicLong DEBIT_REQUESTS = new AtomicLong();
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final class Resources {
        static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                .withExposedPorts(6379);
        static final MockWebServer PAYMENTS = new MockWebServer();
        static {
            REDIS.start();
            PAYMENTS.setDispatcher(new Dispatcher() {
                @Override public MockResponse dispatch(RecordedRequest request) {
                    if (!AVAILABLE.get()) return new MockResponse().setResponseCode(503);
                    if ("GET".equals(request.getMethod()) && "/balance".equals(request.getPath())) {
                        return json("{\"balance\":" + BALANCE.get() + "}");
                    }
                    if ("POST".equals(request.getMethod()) && "/payments".equals(request.getPath())) {
                        DEBIT_REQUESTS.incrementAndGet();
                        try {
                            long amount = JSON.readTree(request.getBody().readUtf8()).get("amount").longValue();
                            while (true) {
                                long before = BALANCE.get();
                                if (amount > before) return json("{\"approved\":false,\"balance\":" + before + "}");
                                if (BALANCE.compareAndSet(before, before - amount)) {
                                    return json("{\"approved\":true,\"balance\":" + (before - amount) + "}");
                                }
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
        registry.add("app.payment.base-url", () -> Resources.PAYMENTS.url("/").toString().replaceFirst("/$", ""));
    }
}
