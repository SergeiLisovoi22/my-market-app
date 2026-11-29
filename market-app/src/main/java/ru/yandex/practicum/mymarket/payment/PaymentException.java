package ru.yandex.practicum.mymarket.payment;

public class PaymentException extends RuntimeException {
    public enum Reason { INSUFFICIENT_FUNDS, UNAVAILABLE }
    private final Reason reason;
    public PaymentException(Reason reason) {
        super(reason == Reason.INSUFFICIENT_FUNDS ? "Недостаточно средств на балансе" : "Сервис платежей недоступен");
        this.reason = reason;
    }
    public Reason reason() { return reason; }
}
