package com.guild.app.pbstatus;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Le https://cerberus-games.com/kbase/pb/ sem login. Sem cookie a kbase ja vem no FORCE&STEEL (srv=1, o nosso):
 * so escolhe o servidor (/kbase/server?srv=, guardado em cookie) se a pagina vier com outro. A escolha responde 303
 * para a pagina inicial do forum, que barra o IP do servidor (HTTP 403 em prod, 15/12/2026): o redirecionamento nao e
 * seguido. Depois de uma falha espera 30 s antes de tentar de novo.
 */
@Slf4j
@Component
public class CerberusPbStatusClient implements PbStatusSource {
    // 10 min: desde 15/12/2026 a Cerberus barra o IP do servidor (403); quem le sao as DLLs (PbStatusService.claimRelay).
    // Tenta de novo de vez em quando, caso liberem.
    static final Duration ERROR_PAUSE = Duration.ofMinutes(10);
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36";

    private final String base, server;
    private final HttpClient http;
    private volatile Instant pausedUntil = Instant.EPOCH;
    Clock clock = Clock.systemUTC();

    public CerberusPbStatusClient(@Value("${guild.market.url:https://cerberus-games.com}") String base,
                                  @Value("${guild.pb-status.server:1}") String server) {
        this.base = base.replaceAll("/+$", "");
        this.server = server;
        this.http = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public synchronized Optional<String> page() {
        if (clock.instant().isBefore(pausedUntil)) return Optional.empty();
        try {
            String page = get(base + "/kbase/pb/");
            if (onServer(page)) return Optional.of(page);
            choose();
            page = get(base + "/kbase/pb/");
            if (!onServer(page)) throw new IllegalStateException("a kbase nao trocou para o servidor " + server);
            return Optional.of(page);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            pausedUntil = clock.instant().plus(ERROR_PAUSE);
            log.warn("Status de PB da kbase pausado por {}: {}", ERROR_PAUSE, e.getMessage());
            return Optional.empty();
        }
    }

    /** O seletor da pagina marca o servidor atual: {@code <option value="1" selected="selected">}. */
    boolean onServer(String page) {
        return page.contains("<option value=\"" + server + "\" selected");
    }

    /** Escolhe o servidor: 2xx/3xx ok (303 para a pagina inicial, que nao e seguida). */
    private void choose() throws Exception {
        String url = base + "/kbase/server?srv=" + server;
        HttpResponse<Void> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", UA).GET().build(), HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() >= 400) throw new IllegalStateException("HTTP " + response.statusCode() + " em " + url);
    }

    private String get(String url) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", UA).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode() + " em " + url);
        return response.body();
    }
}
