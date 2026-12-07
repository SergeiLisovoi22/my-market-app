package ru.yandex.practicum.mymarket.cart;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.Modifying;

public interface CartLineRepository extends ReactiveCrudRepository<CartLine, Long> {
    Flux<CartLine> findAllByUsernameOrderByIdAsc(String username);
    Mono<CartLine> findByUsernameAndItemId(String username, long itemId);
    @Modifying
    @Query("DELETE FROM cart_lines WHERE username = :username")
    Mono<Integer> deleteByUsername(String username);
}
