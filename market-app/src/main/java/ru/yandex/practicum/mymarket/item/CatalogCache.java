package ru.yandex.practicum.mymarket.item;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Cache-aside for catalog data only. Cart quantities and order snapshots are never cached. */
@Service
public class CatalogCache {
    private static final Logger log = LoggerFactory.getLogger(CatalogCache.class);
    private final ItemRepository repository;
    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper json;
    private final Duration ttl;
    // H2 is in-memory and this app has one instance. A new namespace prevents stale hits
    // after a restart or successful import. Old keys expire naturally, without KEYS/FLUSHDB.
    private volatile String namespace = newNamespace();

    public CatalogCache(ItemRepository repository, ReactiveStringRedisTemplate redis, ObjectMapper json,
                        @Value("${app.catalog-cache.ttl:PT2M}") Duration ttl) {
        if (ttl.isZero() || ttl.isNegative()) throw new IllegalArgumentException("Cache TTL must be positive");
        this.repository = repository; this.redis = redis; this.json = json; this.ttl = ttl;
    }

    private static String newNamespace() { return "market:catalog:" + UUID.randomUUID() + ":"; }
    public void invalidate() { namespace = newNamespace(); }

    public Mono<ItemEntity> findById(long id) {
        return Mono.defer(() -> {
            String key = namespace + "item:" + id;
            return read(key, Product.class)
                    .switchIfEmpty(Mono.defer(() -> repository.findById(id).map(Product::from)
                            .flatMap(product -> write(key, product).thenReturn(product))))
                    .map(Product::entity);
        });
    }

    /** One Redis MGET and at most one database batch read for missing items. */
    public Flux<ItemEntity> findAllById(List<Long> requested) {
        return Flux.defer(() -> {
            List<Long> ids = requested.stream().distinct().toList();
            if (ids.isEmpty()) return Flux.empty();
            String prefix = namespace + "item:";
            List<String> keys = ids.stream().map(id -> prefix + id).toList();
            return redis.opsForValue().multiGet(keys)
                    .map(values -> {
                        Map<Long, Product> hits = new HashMap<>();
                        for (int i = 0; i < ids.size(); i++) {
                            String value = values.get(i);
                            if (value != null) {
                                try { hits.put(ids.get(i), json.readValue(value, Product.class)); }
                                catch (Exception ex) { log.warn("Ignoring invalid cached product", ex); }
                            }
                        }
                        return hits;
                    })
                    .onErrorResume(ex -> { log.warn("Redis batch read failed; using DB: {}", ex.toString()); return Mono.just(new HashMap<>()); })
                    .defaultIfEmpty(new HashMap<>())
                    .flatMapMany(hits -> {
                        List<Long> missing = ids.stream().filter(id -> !hits.containsKey(id)).toList();
                        Mono<Map<Long, Product>> filled = missing.isEmpty() ? Mono.just(hits)
                                : repository.findAllById(missing).map(Product::from)
                                .flatMap(product -> write(prefix + product.id(), product).thenReturn(product), 8)
                                .collectList().map(products -> {
                                    products.forEach(product -> hits.put(product.id(), product));
                                    return hits;
                                });
                        return filled.flatMapMany(all -> Flux.fromIterable(ids)
                                .filter(all::containsKey).map(id -> all.get(id).entity()));
                    });
        });
    }

    public Mono<CatalogPage> page(String search, String sort, int size, long offset) {
        return Mono.defer(() -> {
            String prefix = namespace;
            String key = prefix + "page:" + digest(search) + ":" + sort + ":" + size + ":" + offset;
            return read(key, CatalogPage.class).switchIfEmpty(Mono.defer(() -> {
                Flux<ItemEntity> found = switch (sort) {
                    case "ALPHA" -> repository.searchAlpha(search, size, offset);
                    case "PRICE" -> repository.searchPrice(search, size, offset);
                    default -> repository.searchDefault(search, size, offset);
                };
                return Mono.zip(found.map(Product::from).collectList(), repository.countMatching(search))
                        .map(tuple -> new CatalogPage(tuple.getT1(), tuple.getT2()))
                        .flatMap(page -> write(key, page).thenReturn(page));
            }));
        });
    }

    private <T> Mono<T> read(String key, Class<T> type) {
        return redis.opsForValue().get(key).flatMap(value -> Mono.fromCallable(() -> json.readValue(value, type)))
                .onErrorResume(ex -> { log.warn("Redis read failed; using DB: {}", ex.toString()); return Mono.empty(); });
    }

    private Mono<Void> write(String key, Object value) {
        return Mono.fromCallable(() -> json.writeValueAsString(value))
                .flatMap(encoded -> redis.opsForValue().set(key, encoded, ttl)).then()
                .onErrorResume(ex -> { log.warn("Redis write failed: {}", ex.toString()); return Mono.empty(); });
    }

    private static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    public record Product(long id, String title, String description, String imgPath, long price) {
        static Product from(ItemEntity item) {
            return new Product(item.getId(), item.getTitle(), item.getDescription(), item.getImgPath(), item.getPrice());
        }
        public ItemEntity entity() {
            ItemEntity item = new ItemEntity(title, description, imgPath, price);
            item.setId(id);
            return item;
        }
    }
    public record CatalogPage(List<Product> products, long total) { }
}
