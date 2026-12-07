package ru.yandex.practicum.mymarket.cart;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Service
public class CartLockService {
    private final DatabaseClient client;
    public CartLockService(DatabaseClient client) { this.client = client; }

    /** Вызывается внутри реактивной транзакции, перед чтением/изменением корзины. */
    public Mono<Void> lock(String username) {
        return client.sql("SELECT username FROM app_users WHERE username = :username FOR UPDATE")
                .bind("username", username)
                .map((row, metadata) -> row.get("username", String.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("Не найдена строка блокировки корзины")))
                .then();
    }
    /** Must be called under the same user row lock as checkout preparation. */
    public Mono<Void> ensureNoPendingCheckout(String username) {
        return client.sql("SELECT id FROM checkout_attempts WHERE username = :username")
                .bind("username", username).map((row, metadata) -> row.get("id", Long.class)).one()
                .hasElement().flatMap(pending -> pending
                        ? Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,
                                "Сначала завершите ожидающую оплату в корзине"))
                        : Mono.empty());
    }
}
