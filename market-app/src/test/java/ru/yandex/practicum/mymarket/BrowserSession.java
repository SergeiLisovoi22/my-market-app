package ru.yandex.practicum.mymarket;

import org.jsoup.Jsoup;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import static org.assertj.core.api.Assertions.assertThat;

final class BrowserSession {
    private BrowserSession() { }

    static Session login(WebTestClient raw, String username, String password) {
        var page = raw.get().uri("/login").exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult();
        ResponseCookie initial = page.getResponseCookies().getFirst("SESSION");
        assertThat(initial).isNotNull();
        String csrf = Jsoup.parse(page.getResponseBody()).selectFirst("input[name=_csrf]").val();
        var result = raw.post().uri("/login").cookie("SESSION", initial.getValue())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData("username", username).with("password", password).with("_csrf", csrf))
                .exchange().expectStatus().is3xxRedirection().expectBody().returnResult();
        assertThat(result.getResponseHeaders().getLocation().toString()).doesNotContain("error");
        ResponseCookie authenticated = result.getResponseCookies().getFirst("SESSION");
        String id = authenticated == null ? initial.getValue() : authenticated.getValue();
        WebTestClient withCookie = raw.mutate().defaultCookie("SESSION", id).build();
        var catalog = withCookie.get().uri("/items").exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult();
        var document = Jsoup.parse(catalog.getResponseBody());
        assertThat(document.selectFirst(".buyer-name").text()).isEqualTo(username);
        String token = document.selectFirst("form[action='/logout'] input[name=_csrf]").val();
        return new Session(id, token, withCookie.mutate().defaultHeader("X-CSRF-TOKEN", token).build());
    }

    record Session(String id, String csrf, WebTestClient client) { }
}
