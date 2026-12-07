package ru.yandex.practicum.mymarket.order;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface CheckoutAttemptRepository extends ReactiveCrudRepository<CheckoutAttempt, Long> {
    Mono<CheckoutAttempt> findByUsername(String username);
    Mono<CheckoutAttempt> findByUsernameAndOperationId(String username, String operationId);

    @Modifying
    @Query("DELETE FROM checkout_attempts WHERE username = :username AND operation_id = :operationId")
    Mono<Integer> deleteAttempt(String username, String operationId);
}
