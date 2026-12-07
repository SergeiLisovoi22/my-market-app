package ru.yandex.practicum.mymarket.web;

import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@ControllerAdvice(assignableTypes = {ItemsController.class, CartController.class, OrdersController.class,
        CatalogImportController.class, LoginController.class})
public class PageSecurityModel {
    @ModelAttribute("buyer")
    public Mono<String> buyer(ServerWebExchange exchange) { return CurrentUser.name(exchange); }

    @ModelAttribute("csrf")
    public Mono<CsrfToken> csrf(ServerWebExchange exchange) {
        Mono<CsrfToken> token = exchange.getAttribute(CsrfToken.class.getName());
        return token == null ? Mono.empty() : token;
    }
}
