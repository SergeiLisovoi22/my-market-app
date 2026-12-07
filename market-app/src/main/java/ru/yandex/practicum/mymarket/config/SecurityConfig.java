package ru.yandex.practicum.mymarket.config;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseCookie;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.logout.DelegatingServerLogoutHandler;
import org.springframework.security.web.server.authentication.logout.SecurityContextServerLogoutHandler;
import org.springframework.security.web.server.authentication.logout.WebSessionServerLogoutHandler;
import org.springframework.security.web.server.csrf.XorServerCsrfTokenRequestAttributeHandler;
import reactor.core.publisher.Mono;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean ReactiveUserDetailsService users(DatabaseClient db) {
        return username -> db.sql("SELECT username, password_hash FROM app_users WHERE username = :username")
                .bind("username", username)
                .map((row, metadata) -> User.withUsername(row.get("username", String.class))
                        .password(row.get("password_hash", String.class)).roles("BUYER").build())
                .one();
    }

    @Bean SecurityWebFilterChain marketSecurity(ServerHttpSecurity http, ReactiveUserDetailsService users,
                                                 PasswordEncoder encoder) {
        var manager = new UserDetailsRepositoryReactiveAuthenticationManager(users);
        manager.setPasswordEncoder(encoder);
        var csrf = new XorServerCsrfTokenRequestAttributeHandler();
        csrf.setTokenFromMultipartDataEnabled(true);
        return http.authenticationManager(manager)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.GET, "/", "/items", "/items/{id}", "/images/**", "/login").permitAll()
                        .pathMatchers(HttpMethod.POST, "/login").permitAll()
                        .anyExchange().hasRole("BUYER"))
                .csrf(config -> config.csrfTokenRequestHandler(csrf))
                .formLogin(form -> form.loginPage("/login"))
                .logout(logout -> logout.logoutHandler(new DelegatingServerLogoutHandler(
                        new SecurityContextServerLogoutHandler(), new WebSessionServerLogoutHandler(),
                        (exchange, authentication) -> Mono.fromRunnable(() -> exchange.getExchange().getResponse()
                                .addCookie(ResponseCookie.from("SESSION", "").path("/").httpOnly(true)
                                        .sameSite("Lax").maxAge(Duration.ZERO).build())))))
                .build();
    }
}
