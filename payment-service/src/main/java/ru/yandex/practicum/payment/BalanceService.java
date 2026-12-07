package ru.yandex.practicum.payment;

import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** In-memory ledger. One short critical section protects both balances and recorded decisions. */
@Service
public class BalanceService {
    private final long initialBalance;
    private final Object ledgerLock = new Object();
    private final Map<String, Long> accounts = new HashMap<>();
    private final Map<String, RecordedPayment> operations = new HashMap<>();

    public BalanceService(@Value("${app.payment.initial-balance:100000}") long initialBalance) {
        if (initialBalance < 0) throw new IllegalArgumentException("Negative initial balance");
        this.initialBalance = initialBalance;
    }

    private static void validateId(String value, String name) {
        if (value == null || !value.matches("[a-zA-Z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid " + name);
        }
    }

    public Mono<Long> balance(String accountId) {
        return Mono.fromSupplier(() -> {
            validateId(accountId, "account id");
            synchronized (ledgerLock) {
                return accounts.getOrDefault(accountId, initialBalance);
            }
        });
    }

    public Mono<Decision> pay(String operationId, String accountId, long amount) {
        return Mono.fromSupplier(() -> {
            validateId(operationId, "operation id");
            validateId(accountId, "account id");
            if (amount < 0) throw new IllegalArgumentException("Negative amount");
            synchronized (ledgerLock) {
                RecordedPayment previous = operations.get(operationId);
                if (previous != null) {
                    if (!previous.accountId().equals(accountId) || previous.amount() != amount) {
                        throw new PaymentConflictException();
                    }
                    return previous.decision();
                }
                long current = accounts.getOrDefault(accountId, initialBalance);
                boolean approved = amount <= current;
                long remaining = approved ? current - amount : current;
                Decision decision = new Decision(approved, remaining);
                if (approved) accounts.put(accountId, remaining);
                operations.put(operationId, new RecordedPayment(accountId, amount, decision));
                return decision;
            }
        });
    }

    private record RecordedPayment(String accountId, long amount, Decision decision) { }
    public record Decision(boolean approved, long balance) { }
}
