package ru.yandex.practicum.mymarket.order;

import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.CartLineRepository;
import ru.yandex.practicum.mymarket.cart.CartLockService;
import ru.yandex.practicum.mymarket.common.Money;
import ru.yandex.practicum.mymarket.cart.CartService;
import ru.yandex.practicum.mymarket.cart.CartDto;
import ru.yandex.practicum.mymarket.payment.PaymentException;
import ru.yandex.practicum.mymarket.payment.PaymentService;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final OrderLineRepository orderLines;
    private final CartLineRepository cartLines;
    private final CartService cart;
    private final CartLockService lock;
    private final TransactionalOperator tx;
    private final PaymentService payment;
    private final CheckoutAttemptRepository attempts;
    private final ObjectMapper json;

    public OrderService(OrderRepository orders, OrderLineRepository orderLines,
                        CartLineRepository cartLines, CartService cart,
                        CartLockService lock, TransactionalOperator tx, PaymentService payment,
                        CheckoutAttemptRepository attempts, ObjectMapper json) {
        this.orders = orders; this.orderLines = orderLines; this.cartLines = cartLines;
        this.cart = cart; this.lock = lock; this.tx = tx; this.payment = payment;
        this.attempts = attempts; this.json = json;
    }

    public Mono<Long> checkout(String username) {
        // Phase 1 commits the id and exact snapshot before any remote payment call.
        return prepare(username).flatMap(attempt -> {
            CartDto snapshot = decode(attempt);
            // Phase 2 has no open database transaction or row lock.
            return payment.pay(attempt.getOperationId(), username, snapshot.total())
                    .onErrorResume(PaymentException.class, error -> {
                        if (error.reason() != PaymentException.Reason.INSUFFICIENT_FUNDS) {
                            // Unknown outcome (timeout, unavailable, authorization failure): keep the attempt.
                            return Mono.error(error);
                        }
                        // A definitive decline allows a fresh purchase with a new operation id.
                        return discardDeclined(attempt).then(Mono.error(error));
                    })
                    // Phase 3 is a new transaction; retry can finish it after a failed commit.
                    .then(Mono.defer(() -> complete(attempt, snapshot)));
        });
    }

    public Mono<CartDto> pendingCart(String username) {
        return attempts.findByUsername(username).map(this::decode);
    }

    private Mono<CheckoutAttempt> prepare(String username) {
        return lock.lock(username)
                .then(Mono.defer(() -> attempts.findByUsername(username)))
                .switchIfEmpty(Mono.defer(() -> cart.getCartFromDatabase(username).flatMap(snapshot -> {
                    if (snapshot.items().isEmpty()) return Mono.error(new EmptyCartException());
                    return attempts.save(new CheckoutAttempt(UUID.randomUUID().toString(), username, encode(snapshot)));
                })))
                .as(tx::transactional);
    }

    private Mono<Void> discardDeclined(CheckoutAttempt attempt) {
        return lock.lock(attempt.getUsername())
                .then(Mono.defer(() -> attempts.deleteAttempt(attempt.getUsername(), attempt.getOperationId())))
                .then().as(tx::transactional);
    }

    private Mono<Long> complete(CheckoutAttempt attempt, CartDto snapshot) {
        String username = attempt.getUsername();
        String operationId = attempt.getOperationId();
        return lock.lock(username)
                .then(Mono.defer(() -> orders.findByOperationIdAndUsername(operationId, username)))
                .map(PurchaseOrder::getId)
                // A concurrent retry may already have completed this purchase.
                .switchIfEmpty(Mono.defer(() -> attempts.findByUsernameAndOperationId(username, operationId)
                        .switchIfEmpty(Mono.error(new IllegalStateException("Checkout attempt missing")))
                        .then(Mono.defer(() -> orders.save(new PurchaseOrder(username, snapshot.total(), operationId))))
                        .flatMap(saved -> orderLines.saveAll(Flux.fromIterable(snapshot.items())
                                        .map(item -> new OrderLine(saved.getId(), item.id(), item.title(),
                                                item.price(), item.count(), item.imgPath())))
                                .then(cartLines.deleteByUsername(username))
                                .then(attempts.deleteAttempt(username, operationId))
                                .thenReturn(saved.getId()))))
                .as(tx::transactional);
    }

    private String encode(CartDto snapshot) {
        try { return json.writeValueAsString(snapshot); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot save checkout snapshot", error); }
    }

    private CartDto decode(CheckoutAttempt attempt) {
        try { return json.readValue(attempt.getSnapshotJson(), CartDto.class); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot read checkout snapshot", error); }
    }

    public Mono<List<OrderDto>> list(String username) {
        return orders.findAllByUsernameOrderByIdDesc(username).collectList()
                .flatMap(all -> {
                    if (all.isEmpty()) return Mono.just(List.of());
                    List<Long> ids = all.stream().map(PurchaseOrder::getId).toList();
                    return orderLines.findByOrderIds(ids).collectList()
                            .map(lines -> {
                                Map<Long, List<OrderItemDto>> grouped = lines.stream().collect(Collectors.groupingBy(
                                        OrderLine::getOrderId, Collectors.mapping(OrderService::toItem, Collectors.toList())));
                                return all.stream().map(order -> new OrderDto(order.getId(),
                                        List.copyOf(grouped.getOrDefault(order.getId(), List.of())), order.getTotalSum())).toList();
                            });
                });
    }

    public long totalOfOrders(List<OrderDto> all) {
        long total = 0;
        for (OrderDto order : all) total = Money.add(total, order.totalSum());
        return total;
    }

    public Mono<OrderDto> get(String username, long id) {
        return orders.findByIdAndUsername(id, username)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Заказ не найден")))
                .flatMap(this::toDto);
    }

    private static OrderItemDto toItem(OrderLine line) {
        return new OrderItemDto(line.getItemId(), line.getTitle(), line.getPrice(), line.getCount(), line.getImgPath());
    }

    private Mono<OrderDto> toDto(PurchaseOrder order) {
        return orderLines.findByOrderIdOrderByIdAsc(order.getId())
                .map(OrderService::toItem)
                .collectList().map(items -> new OrderDto(order.getId(), items, order.getTotalSum()));
    }
}
