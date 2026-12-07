package ru.yandex.practicum.payment;

public class PaymentConflictException extends RuntimeException {
    public PaymentConflictException() { super("Operation id already used with a different account or amount"); }
}
