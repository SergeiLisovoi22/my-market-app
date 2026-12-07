package ru.yandex.practicum.mymarket.payment;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.payment.generated.api.PaymentsApi;
import ru.yandex.practicum.mymarket.payment.generated.model.PaymentRequest;

@Service
public class PaymentService {
    private final PaymentsApi api;
    private final Duration timeout;
    public PaymentService(PaymentsApi api, @Value("${app.payment.timeout:PT2S}") Duration timeout) {
        this.api = api; this.timeout = timeout;
    }

    public Mono<Long> balance(String username) {
        return Mono.defer(() -> api.getBalance(username)).timeout(timeout)
                .filter(result -> result.getBalance() != null && result.getBalance() >= 0)
                .map(result -> result.getBalance())
                .switchIfEmpty(Mono.error(unavailable()))
                .onErrorMap(error -> !(error instanceof PaymentException), error -> unavailable());
    }

    public Mono<Void> pay(String operationId, String username, long amount) {
        // The persisted operation id is reused by checkout after an uncertain result.
        return Mono.defer(() -> api.pay(new PaymentRequest().operationId(operationId).accountId(username).amount(amount))).timeout(timeout)
                .filter(result -> result.getApproved() != null && result.getBalance() != null && result.getBalance() >= 0)
                .switchIfEmpty(Mono.error(unavailable()))
                .onErrorMap(error -> !(error instanceof PaymentException), error -> unavailable())
                .flatMap(result -> Boolean.TRUE.equals(result.getApproved()) ? Mono.empty()
                        : Mono.error(new PaymentException(PaymentException.Reason.INSUFFICIENT_FUNDS)));
    }

    private static PaymentException unavailable() { return new PaymentException(PaymentException.Reason.UNAVAILABLE); }
}
