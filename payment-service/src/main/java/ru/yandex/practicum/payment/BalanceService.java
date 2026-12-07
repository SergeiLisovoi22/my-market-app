package ru.yandex.practicum.payment;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** Independent in-memory accounts. Compare-and-set prevents concurrent overspending. */
@Service
public class BalanceService {
    private final long initialBalance;
    private final ConcurrentHashMap<String, AtomicLong> accounts = new ConcurrentHashMap<>();

    public BalanceService(@Value("${app.payment.initial-balance:100000}") long initialBalance) {
        if (initialBalance < 0) throw new IllegalArgumentException("Negative initial balance");
        this.initialBalance = initialBalance;
    }

    private AtomicLong account(String accountId) {
        if (accountId == null || !accountId.matches("[a-zA-Z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid account id");
        }
        return accounts.computeIfAbsent(accountId, ignored -> new AtomicLong(initialBalance));
    }

    public Mono<Long> balance(String accountId) { return Mono.fromSupplier(() -> account(accountId).get()); }

    public Mono<Decision> pay(String accountId, long amount) {
        return Mono.fromSupplier(() -> {
            if (amount < 0) throw new IllegalArgumentException("Negative amount");
            AtomicLong balance = account(accountId);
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
