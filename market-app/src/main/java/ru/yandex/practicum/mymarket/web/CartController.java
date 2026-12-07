package ru.yandex.practicum.mymarket.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.CartService;
import ru.yandex.practicum.mymarket.payment.PaymentService;
import ru.yandex.practicum.mymarket.payment.PaymentException;

@Controller
public class CartController {
    private final CartService cart;
    private final PaymentService payment;
    public CartController(CartService cart, PaymentService payment) { this.cart = cart; this.payment = payment; }

    @GetMapping({"/cart", "/cart/items"})
    public Mono<String> show(Model model, ServerWebExchange exchange) {
        return CurrentUser.required(exchange).flatMap(username -> cart.getCart(username).flatMap(dto -> {
            model.addAttribute("items", dto.items());
            model.addAttribute("total", dto.total());
            model.addAttribute("canBuy", false);
            if (dto.items().isEmpty()) return Mono.just("cart");
            return payment.balance(username).map(balance -> {
                model.addAttribute("balance", balance);
                model.addAttribute("canBuy", balance >= dto.total());
                if (balance < dto.total()) model.addAttribute("paymentError", "Недостаточно средств на балансе");
                return "cart";
            }).onErrorResume(PaymentException.class, error -> {
                model.addAttribute("paymentError", error.getMessage());
                return Mono.just("cart");
            });
        }));
    }

    @PostMapping("/cart/items")
    public Mono<String> change(ServerWebExchange exchange) {
        return exchange.getFormData()
                .flatMap(form -> CurrentUser.required(exchange).flatMap(username -> cart.change(username, FormValues.longValue(form, "id"), FormValues.action(form))))
                .thenReturn("redirect:/cart/items");
    }
}
