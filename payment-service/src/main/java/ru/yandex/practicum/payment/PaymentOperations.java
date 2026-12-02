package ru.yandex.practicum.payment;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.payment.generated.api.PaymentsApiDelegate;
import ru.yandex.practicum.payment.generated.model.BalanceResponse;
import ru.yandex.practicum.payment.generated.model.PaymentRequest;
import ru.yandex.practicum.payment.generated.model.PaymentResponse;

@Service
public class PaymentOperations implements PaymentsApiDelegate {
    private final BalanceService service;
    public PaymentOperations(BalanceService service) { this.service = service; }

    @Override
    public Mono<ResponseEntity<BalanceResponse>> getBalance(ServerWebExchange exchange) {
        return service.balance().map(value -> ResponseEntity.ok(new BalanceResponse().balance(value)));
    }

    @Override
    public Mono<ResponseEntity<PaymentResponse>> pay(Mono<PaymentRequest> request, ServerWebExchange exchange) {
        return request.switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing payment")))
                .flatMap(body -> {
                    if (body.getAmount() == null || body.getAmount() < 0) {
                        return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid amount"));
                    }
                    return service.pay(body.getAmount());
                })
                .map(result -> ResponseEntity.ok(new PaymentResponse().approved(result.approved()).balance(result.balance())));
    }
}
