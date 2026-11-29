package ru.yandex.practicum.mymarket.item;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class CatalogCacheBatchTest {
    @Test void loadsOnlyMissingProductsInOneDatabaseBatchAndCachesThem() throws Exception {
        ItemRepository repository = mock(ItemRepository.class);
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        ObjectMapper json = new ObjectMapper();
        Duration ttl = Duration.ofMinutes(2);
        CatalogCache cache = new CatalogCache(repository, redis, json, ttl);
        ItemEntity first = new ItemEntity("first", "description", "images/ball.svg", 10); first.setId(1L);
        ItemEntity second = new ItemEntity("second", "description", "images/ball.svg", 20); second.setId(2L);
        ItemEntity third = new ItemEntity("third", "description", "images/ball.svg", 30); third.setId(3L);
        when(values.multiGet(anyList())).thenReturn(Mono.just(Arrays.asList(json.writeValueAsString(CatalogCache.Product.from(first)), null, null)));
        when(repository.findAllById(List.of(2L, 3L))).thenReturn(Flux.just(third, second));
        when(values.set(anyString(), anyString(), eq(ttl))).thenReturn(Mono.just(true));
        StepVerifier.create(cache.findAllById(List.of(1L, 2L, 3L)).collectList())
                .assertNext(items -> assertThat(items).extracting(ItemEntity::getId).containsExactly(1L, 2L, 3L))
                .verifyComplete();
        verify(values).multiGet(anyList());
        verify(repository).findAllById(List.of(2L, 3L));
        verifyNoMoreInteractions(repository);
        verify(values, times(2)).set(anyString(), anyString(), eq(ttl));
    }

    @Test void redisReadAndWriteErrorsFallBackToDatabase() {
        ItemRepository repository = mock(ItemRepository.class);
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        Duration ttl = Duration.ofMinutes(2);
        when(values.get(anyString())).thenReturn(Mono.error(new IllegalStateException("Redis offline")));
        when(values.set(anyString(), anyString(), eq(ttl))).thenReturn(Mono.error(new IllegalStateException("Redis offline")));
        ItemEntity item = new ItemEntity("first", "description", "images/ball.svg", 10); item.setId(1L);
        when(repository.findById(1L)).thenReturn(Mono.just(item));
        CatalogCache cache = new CatalogCache(repository, redis, new ObjectMapper(), ttl);
        StepVerifier.create(cache.findById(1L)).assertNext(found -> assertThat(found.getPrice()).isEqualTo(10)).verifyComplete();
        verify(repository).findById(1L);
    }
}
