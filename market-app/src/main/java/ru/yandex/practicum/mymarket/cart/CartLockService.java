package ru.yandex.practicum.mymarket.cart;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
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
}
