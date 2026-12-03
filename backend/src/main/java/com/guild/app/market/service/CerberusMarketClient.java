package com.guild.app.market.service;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Lê o market da Cerberus com a conta da guild (guild.market.*). O market só abre logado: guarda os cookies
 * do XenForo e, se uma página voltar deslogada, entra de novo uma vez.
 * <p>
 * Uma leitura só: a página do market inteiro (/market/?sort=priceup, sem filtro de item) é baixada no máximo uma
 * vez a cada SNAPSHOT_TTL (5 min) e guardada separada por código; o preço do tooltip e os alertas leem dessa
 * cópia, sem ir ao site de novo. Ninguém pedindo = nenhuma leitura. Se o site falhar, não tenta de novo antes
 * de ERROR_PAUSE e devolve vazio (quem chama fica com o último valor que tinha).
 * <p>
 * Pressupõe que a página sem filtro traz TODOS os anúncios numa página só, como a busca por código (a barra de
 * páginas só divide o total por 12, e page= é ignorado; visto em 11/11/2026 na busca). Se o site paginar de
 * verdade, itens fora da primeira página aparecem como "sem anúncio".
 */
@Slf4j
@Component
public class CerberusMarketClient implements MarketSource {
    static final Duration SNAPSHOT_TTL = Duration.ofMinutes(5), ERROR_PAUSE = Duration.ofMinutes(5),
        LOGIN_PAUSE = Duration.ofMinutes(30);
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36";

    private final String base, login, password;
    private final String server;
    private final HttpClient http;
    private volatile Instant pausedUntil = Instant.EPOCH;
    /** Market inteiro da última leitura, por código; null = ainda não leu. */
    private Snapshot snapshot;
    Clock clock = Clock.systemUTC();

    private record Snapshot(Instant readAt, Map<String, List<MarketPage.Listing>> byCode) {}

    public CerberusMarketClient(@Value("${guild.market.url:https://cerberus-games.com}") String base,
                                @Value("${guild.market.login:}") String login,
                                @Value("${guild.market.password:}") String password,
                                @Value("${guild.market.server:1}") String server) {
        this.base = base.replaceAll("/+$", "");
        this.login = login;
        this.password = password;
        if (!server.matches("[0-9]{1,3}")) throw new IllegalArgumentException("Invalid market server");
        this.server = server;
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        this.http = HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    @Override
    public synchronized Optional<List<MarketPage.Listing>> listings(String code) {
        if (login.isBlank()) return Optional.empty();
        Snapshot s = snapshot;
        if (s == null || !s.readAt().plus(SNAPSHOT_TTL).isAfter(clock.instant())) {
            s = read();
            if (s == null) return Optional.empty();
        }
        return Optional.of(s.byCode().getOrDefault(code, List.of()));
    }

    /** Baixa o market inteiro (uma página) e troca a cópia guardada; null = não deu (pausado). */
    private Snapshot read() {
        if (clock.instant().isBefore(pausedUntil)) return null;
        try {
            MarketPage p = page();
            if (p == null) return null;
            Map<String, List<MarketPage.Listing>> byCode = new HashMap<>();
            for (MarketPage.Listing l : p.listings()) byCode.computeIfAbsent(l.code(), c -> new ArrayList<>()).add(l);
            byCode.replaceAll((c, list) -> List.copyOf(list));
            snapshot = new Snapshot(clock.instant(), Map.copyOf(byCode));
            log.debug("Market da Cerberus: {} anúncios de {} itens", p.listings().size(), byCode.size());
            return snapshot;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            pause(ERROR_PAUSE, "falha ao ler o market: " + e.getMessage());
            return null;
        }
    }

    /** O market inteiro, logado; null = não conseguiu entrar (já pausado). */
    private MarketPage page() throws Exception {
        String url = base + "/market/?sort=priceup";
        MarketPage p = MarketPage.parse(get(url));
        if (p.loggedIn()) return selectedPage(url, p);
        if (!signIn()) {
            pause(LOGIN_PAUSE, "não conseguiu entrar no market com a conta " + login);
            return null;
        }
        p = MarketPage.parse(get(url));
        if (!p.loggedIn()) {
            pause(LOGIN_PAUSE, "market continua deslogado depois de entrar");
            return null;
        }
        return selectedPage(url, p);
    }

    private MarketPage selectedPage(String url, MarketPage page) throws Exception {
        if (!server.equals(page.server())) {
            get(base + "/kbase/server?srv=" + server);
            page = MarketPage.parse(get(url));
        }
        if (!page.loggedIn() || !server.equals(page.server()) || !page.market())
            throw new IllegalStateException("Market context not confirmed");
        return page;
    }

    /** Login do XenForo: token CSRF da página de login, depois POST /login/login. */
    private boolean signIn() throws Exception {
        Element html = Jsoup.parse(get(base + "/login/")).selectFirst("html");
        String token = html == null ? "" : html.attr("data-csrf");
        if (token.isEmpty()) return false;
        Map<String, String> form = new LinkedHashMap<>();
        form.put("login", login);
        form.put("password", password);
        form.put("remember", "1");
        form.put("_xfToken", token);
        form.put("_xfRedirect", base + "/market");
        String body = form.entrySet().stream()
            .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
        HttpResponse<String> response = http.send(request(base + "/login/login")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        boolean ok = MarketPage.parse(response.body()).loggedIn();
        if (ok) log.info("Market da Cerberus: entrou com a conta {}", login);
        return ok;
    }

    private String get(String url) throws Exception {
        HttpResponse<String> response = http.send(request(url).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        // 403 é a página de login do XenForo (deslogado): o corpo diz isso pelo data-logged-in.
        if (response.statusCode() != 200 && response.statusCode() != 403) throw new IllegalStateException("HTTP " + response.statusCode());
        return response.body();
    }

    private HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9");
    }

    private void pause(Duration duration, String reason) {
        pausedUntil = clock.instant().plus(duration);
        log.warn("Market da Cerberus pausado por {}: {}", duration, reason);
    }
}
