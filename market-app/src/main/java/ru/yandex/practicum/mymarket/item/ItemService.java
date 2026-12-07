package ru.yandex.practicum.mymarket.item;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.CartService;

@Service
public class ItemService {
    private final CatalogCache items;
    private final CartService cart;

    public ItemService(CatalogCache items, CartService cart) {
        this.items = items;
        this.cart = cart;
    }

    public Mono<ItemPage> list(String username, String search, String sort, int pageNumber, int pageSize) {
        String requestedSort = sort == null ? "NO" : sort.toUpperCase();
        String validSort = List.of("NO", "ALPHA", "PRICE").contains(requestedSort) ? requestedSort : "NO";
        int size = List.of(2, 5, 10, 20, 50, 100).contains(pageSize) ? pageSize : 5;
        int page = Math.max(1, pageNumber);
        long offset = ((long) page - 1L) * size;
        if (offset > Integer.MAX_VALUE) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Указан слишком большой номер страницы"));
        }
        String query = search == null ? "" : search.trim();
        return Mono.zip(items.page(query, validSort, size, offset), cart.quantities(username))
                .map(tuple -> {
                    List<ItemDto> flat = tuple.getT1().products().stream()
                            .map(item -> ItemDto.from(item.entity(), tuple.getT2().getOrDefault(item.id(), 0)))
                            .toList();
                    boolean previous = page > 1;
                    boolean next = offset + flat.size() < tuple.getT1().total() && !flat.isEmpty();
                    return new ItemPage(flat, query, validSort, new PagingDto(size, page, previous, next));
                });
    }

    public Mono<ItemDto> get(String username, long id) {
        return Mono.zip(items.findById(id)
                        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"))),
                        cart.quantities(username))
                .map(tuple -> ItemDto.from(tuple.getT1(), tuple.getT2().getOrDefault(id, 0)));
    }
}
