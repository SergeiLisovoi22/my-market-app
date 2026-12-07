package ru.yandex.practicum.mymarket.order;

import java.util.List;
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

    public OrderService(OrderRepository orders, OrderLineRepository orderLines,
                        CartLineRepository cartLines, CartService cart,
                        CartLockService lock, TransactionalOperator tx, PaymentService payment) {
        this.orders = orders; this.orderLines = orderLines; this.cartLines = cartLines;
        this.cart = cart; this.lock = lock; this.tx = tx; this.payment = payment;
    }

    public Mono<Long> checkout(String username) {
        return lock.lock(username)
                .then(Mono.defer(() -> cart.getCartFromDatabase(username)))
                .flatMap(snapshot -> {
                    if (snapshot.items().isEmpty()) return Mono.error(new EmptyCartException());
                    return orders.save(new PurchaseOrder(username, snapshot.total()))
                            .flatMap(saved -> orderLines.saveAll(Flux.fromIterable(snapshot.items())
                                    .map(item -> new OrderLine(saved.getId(), item.id(), item.title(),
                                            item.price(), item.count(), item.imgPath())))
                                    .then(cartLines.deleteByUsername(username))
                                    // Debit last, after local writes, before commit. Decline rolls back all writes.
                                    .then(Mono.defer(() -> payment.pay(username, snapshot.total())))
                                    .thenReturn(saved.getId()));
                })
                .as(tx::transactional);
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
