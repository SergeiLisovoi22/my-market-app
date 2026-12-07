package ru.yandex.practicum.payment;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;
import static org.assertj.core.api.Assertions.*;

class BalanceServiceTest {
    @Test void debitsAndRejectsWithoutChangingBalance() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("op1", "alice", 70)).expectNext(new BalanceService.Decision(true, 30)).verifyComplete();
        StepVerifier.create(service.pay("op2", "alice", 31)).expectNext(new BalanceService.Decision(false, 30)).verifyComplete();
        StepVerifier.create(service.pay("op3", "alice", 30)).expectNext(new BalanceService.Decision(true, 0)).verifyComplete();
        StepVerifier.create(service.pay("op4", "alice", 0)).expectNext(new BalanceService.Decision(true, 0)).verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(0L).verifyComplete();
    }
    @Test void independentAccounts() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("op1", "alice", 70)).expectNext(new BalanceService.Decision(true, 30)).verifyComplete();
        StepVerifier.create(service.balance("bob")).expectNext(100L).verifyComplete();
        StepVerifier.create(service.pay("op2", "bob", 20)).expectNext(new BalanceService.Decision(true, 80)).verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(30L).verifyComplete();
    }
    @Test void rejectsNegativeAmountsAndInvalidOperationIds() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("op1", "alice", -1)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.pay(null, "alice", 1)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.pay("", "alice", 1)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.balance("alice")).expectNext(100L).verifyComplete();
        assertThatThrownBy(() -> new BalanceService(-1)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void concurrentDebitsCannotOverspend() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(Flux.range(0, 50).flatMap(i -> service.pay("op-" + i, "alice", 10).subscribeOn(Schedulers.parallel()))
                .filter(BalanceService.Decision::approved).count())
                .expectNext(10L).verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(0L).verifyComplete();
    }
    @Test void concurrentRetriesDebitOnlyOnceAndReturnSameDecision() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(Flux.range(0, 50).flatMap(i -> service.pay("same", "alice", 70).subscribeOn(Schedulers.parallel()))
                .collectList()).assertNext(results -> assertThat(results).hasSize(50)
                        .allMatch(result -> result.equals(new BalanceService.Decision(true, 30))))
                .verifyComplete();
        StepVerifier.create(service.balance("alice")).expectNext(30L).verifyComplete();
    }
    @Test void replayReturnsOriginalApprovedAndDeclinedDecisionsAndRejectsChangedPayload() {
        BalanceService service = new BalanceService(100);
        StepVerifier.create(service.pay("first", "alice", 70)).expectNext(new BalanceService.Decision(true, 30)).verifyComplete();
        StepVerifier.create(service.pay("declined", "alice", 31)).expectNext(new BalanceService.Decision(false, 30)).verifyComplete();
        StepVerifier.create(service.pay("second", "alice", 20)).expectNext(new BalanceService.Decision(true, 10)).verifyComplete();
        StepVerifier.create(service.pay("first", "alice", 70)).expectNext(new BalanceService.Decision(true, 30)).verifyComplete();
        StepVerifier.create(service.pay("declined", "alice", 31)).expectNext(new BalanceService.Decision(false, 30)).verifyComplete();
        StepVerifier.create(service.pay("first", "alice", 71)).expectError(PaymentConflictException.class).verify();
        StepVerifier.create(service.pay("first", "bob", 70)).expectError(PaymentConflictException.class).verify();
        StepVerifier.create(service.balance("alice")).expectNext(10L).verifyComplete();
        StepVerifier.create(service.balance("bob")).expectNext(100L).verifyComplete();
    }
}
