package ru.yandex.practicum.payment;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;
import static org.assertj.core.api.Assertions.*;

class BalanceServiceTest {
    @Test void debitsAndRejectsWithoutChangingBalance() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("alice", 70)).expectNext(new BalanceService.Decision(true, 30)).verifyComplete();
        StepVerifier.create(service.pay("alice", 31)).expectNext(new BalanceService.Decision(false, 30)).verifyComplete();
        StepVerifier.create(service.pay("alice", 30)).expectNext(new BalanceService.Decision(true, 0)).verifyComplete();
        StepVerifier.create(service.pay("alice", 0)).expectNext(new BalanceService.Decision(true, 0)).verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(0L).verifyComplete();
    }
    @Test void independentAccounts() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("alice", 70)).expectNext(new BalanceService.Decision(true, 30)).verifyComplete();
        StepVerifier.create(service.balance("bob")).expectNext(100L).verifyComplete();
        StepVerifier.create(service.pay("bob", 20)).expectNext(new BalanceService.Decision(true, 80)).verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(30L).verifyComplete();
    }
    @Test void rejectsNegativeAmounts() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("alice", -1)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.balance("alice")).expectNext(100L).verifyComplete();
        assertThatThrownBy(() -> new BalanceService(-1)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void concurrentDebitsCannotOverspend() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(Flux.range(0, 50).flatMap(i -> service.pay("alice", 10).subscribeOn(Schedulers.parallel()))
                .filter(BalanceService.Decision::approved).count())
                .expectNext(10L).verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(0L).verifyComplete();
    }
}
