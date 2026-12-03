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
 * Lê o market da Cerberus com a conta da guild (guild.market.*), com autorização da staff da Cerberus, que pediu
 * menos requisições. O market só abre logado: guarda os cookies do XenForo e, se uma página voltar deslogada,
 * entra de novo uma vez.
 * <p>
 * Busca por código do item (/market/?like=código&sort=priceup): essa busca traz TODOS os anúncios do item numa
 * página só (visto em 11/11/2026). O market inteiro não dá para baixar: sem filtro são 12 anúncios por página e
 * ~980 páginas (visto em 03/12/2026).
 * <p>
 * Para pedir pouco ao site: o resultado de cada código fica guardado CACHE_TTL (5 min) e serve o tooltip e os
 * alertas; no máximo READS_PER_MINUTE leituras por minuto somando tudo, com pelo menos MIN_GAP entre duas. Um
 * pedido espera a vez até MAX_WAIT; se não der, ou depois de uma falha (ERROR_PAUSE) ou login recusado (LOGIN_PAUSE), devolve vazio sem ir ao site
 * (quem chama fica com o último valor que tinha).
 */
@Slf4j
@Component
public class CerberusMarketClient implements MarketSource {
    static final Duration CACHE_TTL = Duration.ofMinutes(5), MIN_GAP = Duration.ofSeconds(3),
        ERROR_PAUSE = Duration.ofMinutes(5), LOGIN_PAUSE = Duration.ofMinutes(30);
    /** Quanto um pedido espera a vez de ler no site (a DLL desiste do pedido em 8 s). */
    static final Duration MAX_WAIT = Duration.ofSeconds(5);
    static final int READS_PER_MINUTE = 6, CACHE_SIZE = 2000;
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36";

    private final String base, login, password;
    private final String server;
    private final HttpClient http;
    private volatile Instant pausedUntil = Instant.EPOCH;
    private final Map<String, Entry> cache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) { return size() > CACHE_SIZE; }
    };
    /** Instantes das leituras no site no último minuto (páginas do market, sem contar login/troca de servidor). */
    private final Deque<Instant> reads = new ArrayDeque<>();
    private final Object readLock = new Object();
    Clock clock = Clock.systemUTC();
    interface Sleeper { void sleep(Duration d) throws InterruptedException; }
    Sleeper sleeper = d -> Thread.sleep(d.toMillis());

    private record Entry(Instant readAt, List<MarketPage.Listing> listings) {}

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
    public Optional<List<MarketPage.Listing>> listings(String code) {
        if (login.isBlank()) return Optional.empty();
        Instant deadline = clock.instant().plus(MAX_WAIT);
        Entry e = cached(code);
        if (e != null) return Optional.of(e.listings());
        synchronized (readLock) {           // uma leitura no site por vez; o cache não espera por ela
            e = cached(code);               // outro pedido pode ter lido enquanto este esperava
            if (e != null) return Optional.of(e.listings());
            try {
                if (clock.instant().isBefore(pausedUntil) || !takeRead(deadline)) return Optional.empty();
                MarketPage p = page(code);
                if (p == null) return Optional.empty();
                List<MarketPage.Listing> listings = List.copyOf(p.listings());
                synchronized (cache) { cache.put(code, new Entry(clock.instant(), listings)); }
                return Optional.of(listings);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            } catch (Exception ex) {
                pause(ERROR_PAUSE, "falha ao ler o market: " + ex.getMessage());
                return Optional.empty();
            }
        }
    }

    private Entry cached(String code) {
        synchronized (cache) {
            Entry e = cache.get(code);
            return e != null && e.readAt().plus(CACHE_TTL).isAfter(clock.instant()) ? e : null;
        }
    }

    /**
     * Reserva uma leitura: no máximo READS_PER_MINUTE por minuto e MIN_GAP desde a última. Se ainda não pode,
     * espera a vez (a DLL desiste em 8 s), mas só até o deadline; depois disso, false.
     */
    private boolean takeRead(Instant deadline) throws InterruptedException {
        Instant now = clock.instant();
        while (!reads.isEmpty() && !reads.peekFirst().isAfter(now.minusSeconds(60))) reads.pollFirst();
        Instant at = now;
        if (reads.size() >= READS_PER_MINUTE) at = max(at, reads.peekFirst().plusSeconds(60).plusMillis(1));
        if (!reads.isEmpty()) at = max(at, reads.peekLast().plus(MIN_GAP));
        if (at.isAfter(deadline)) return false;
        if (at.isAfter(now)) sleeper.sleep(Duration.between(now, at));
        reads.addLast(clock.instant());
        if (reads.size() > READS_PER_MINUTE) reads.pollFirst();
        return true;
    }

    private static Instant max(Instant a, Instant b) { return a.isAfter(b) ? a : b; }

    /** Os anúncios de um código, logado; null = não conseguiu entrar (já pausado). */
    private MarketPage page(String code) throws Exception {
        String url = base + "/market/?like=" + URLEncoder.encode(code, StandardCharsets.UTF_8) + "&sort=priceup";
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
