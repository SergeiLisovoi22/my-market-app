package ru.yandex.practicum.mymarket.order;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface OrderRepository extends ReactiveCrudRepository<PurchaseOrder, Long> {
    Flux<PurchaseOrder> findAllByUsernameOrderByIdDesc(String username);
    Mono<PurchaseOrder> findByIdAndUsername(long id, String username);
    Mono<PurchaseOrder> findByOperationIdAndUsername(String operationId, String username);
}
