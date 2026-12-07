package ru.yandex.practicum.mymarket.web;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Account identity always comes from Spring Security, never from request parameters. */
final class CurrentUser {
    private CurrentUser() { }
    static Mono<String> name(ServerWebExchange exchange) {
        return exchange.getPrincipal().ofType(Authentication.class)
                .filter(auth -> auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken))
                .map(Authentication::getName).defaultIfEmpty("");
    }
    static Mono<String> required(ServerWebExchange exchange) {
        return name(exchange).filter(name -> !name.isEmpty())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }
}
