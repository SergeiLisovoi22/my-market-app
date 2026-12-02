package ru.yandex.practicum.payment;

import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** Single account, in memory. Compare-and-set prevents concurrent overspending. */
@Service
public class BalanceService {
    private final AtomicLong balance;

    public BalanceService(@Value("${app.payment.initial-balance:100000}") long initialBalance) {
        if (initialBalance < 0) throw new IllegalArgumentException("Negative initial balance");
        balance = new AtomicLong(initialBalance);
    }

    public Mono<Long> balance() { return Mono.fromSupplier(balance::get); }

    public Mono<Decision> pay(long amount) {
        return Mono.fromSupplier(() -> {
            if (amount < 0) throw new IllegalArgumentException("Negative amount");
            while (true) {
                long current = balance.get();
                if (amount > current) return new Decision(false, current);
                long remaining = current - amount;
                if (balance.compareAndSet(current, remaining)) return new Decision(true, remaining);
            }
        });
    }

    public record Decision(boolean approved, long balance) { }
}
