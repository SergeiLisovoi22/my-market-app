package ru.yandex.practicum.mymarket.cart;

import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import ru.yandex.practicum.mymarket.item.ItemEntity;
import ru.yandex.practicum.mymarket.item.CatalogCache;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.common.Money;
import ru.yandex.practicum.mymarket.item.ItemDto;
import ru.yandex.practicum.mymarket.item.ItemRepository;

@Service
public class CartService {
    private final CartLineRepository lines;
    private final ItemRepository items;
    private final CatalogCache cache;
    private final CartLockService lock;
    private final TransactionalOperator tx;

    public CartService(CartLineRepository lines, ItemRepository items, CartLockService lock,
                       TransactionalOperator tx, CatalogCache cache) {
        this.lines = lines; this.items = items; this.lock = lock; this.tx = tx; this.cache = cache;
    }

    public Mono<CartDto> getCart(String username) { return readCart(username, true); }

    // Never use a potentially stale price for checkout or transactional validation.
    public Mono<CartDto> getCartFromDatabase(String username) { return readCart(username, false); }

    private Mono<CartDto> readCart(String username, boolean cached) {
        return lines.findAllByUsernameOrderByIdAsc(username).collectList()
                .flatMap(cartLines -> {
                    if (cartLines.isEmpty()) return Mono.just(new CartDto(List.of(), 0));
                    List<Long> ids = cartLines.stream().map(CartLine::getItemId).toList();
                    // Iterable overload: один SELECT ... IN (...), а не запрос для каждой позиции.
                    return (cached ? cache.findAllById(ids) : items.findAllById(ids)).collectMap(ItemEntity::getId)
                            .map(byId -> {
                                List<ItemDto> found = new ArrayList<>(cartLines.size());
                                long total = 0;
                                for (CartLine line : cartLines) {
                                    ItemEntity item = byId.get(line.getItemId());
                                    if (item == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден");
                                    found.add(ItemDto.from(item, line.getCount()));
                                    total = Money.add(total, Money.lineTotal(item.getPrice(), line.getCount()));
                                }
                                return new CartDto(List.copyOf(found), total);
                            });
                });
    }

    public Mono<Map<Long, Integer>> quantities(String username) {
        if (username.isEmpty()) return Mono.just(Map.of());
        return lines.findAllByUsernameOrderByIdAsc(username).collectMap(CartLine::getItemId, CartLine::getCount);
    }

    public Mono<Void> change(String username, long itemId, CartAction action) {
        return lock.lock(username)
                .then(Mono.defer(() -> lock.ensureNoPendingCheckout(username)))
                .then(lines.findByUsernameAndItemId(username, itemId)
                        .flatMap(line -> updateExisting(line, action).thenReturn(true))
                        .defaultIfEmpty(false)
                        .flatMap(existed -> !existed && action == CartAction.PLUS
                                ? addNew(username, itemId) : Mono.empty()))
                // Если общая стоимость вышла за допустимые границы, откатить изменение.
                .then(Mono.defer(() -> getCartFromDatabase(username)))
                .then()
                .as(tx::transactional);
    }

    private Mono<Void> updateExisting(CartLine line, CartAction action) {
        if (action == CartAction.DELETE || (action == CartAction.MINUS && line.getCount() <= 1)) {
            return lines.delete(line);
        }
        if (action == CartAction.MINUS) {
            line.setCount(line.getCount() - 1);
            return lines.save(line).then();
        }
        if (line.getCount() >= Money.MAX_QUANTITY) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Максимум " + Money.MAX_QUANTITY + " шт. одного товара"));
        }
        return items.findById(line.getItemId())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден")))
                .flatMap(item -> {
                    Money.lineTotal(item.getPrice(), line.getCount() + 1);
                    line.setCount(line.getCount() + 1);
                    return lines.save(line);
                }).then();
    }

    private Mono<Void> addNew(String username, long itemId) {
        return items.findById(itemId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден")))
                .flatMap(item -> {
                    Money.lineTotal(item.getPrice(), 1);
                    return lines.save(new CartLine(username, itemId, 1));
                }).then();
    }
}
