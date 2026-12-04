package com.guild.app.market.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CerberusMarketClientTest {
    HttpServer http;
    String base, selected = "0";
    boolean failSelection, malformed, empty, missingMarket, loggedOut, reauthenticated;
    int status = 200;
    AtomicInteger selections = new AtomicInteger(), reads = new AtomicInteger();
    static final String ITEM = """
        <div class="itemInfo"><div class="itemBlock"><div class="itemName">Keen Talic</div>
        <div class="itemAmount">1 pcs.</div><div class="itemBuy">
        <a class="similarItem" href="/market/?like=irtal01">Find matching items</a>
        <a href="/market/?s=446277"><div class="buy">426 CS</div></a>
        </div></div></div>
        """;
    String page() {
        boolean authenticated = !loggedOut || reauthenticated;
        return "<html data-logged-in='" + authenticated + "'><select name='srv'><option value='" + selected
            + "' selected>server</option></select>" + (missingMarket ? "" : "<select id='sort' name='sort'></select>")
            + (authenticated && selected.equals("1") && !empty ? (malformed ? ITEM.replace("426 CS", "unknown") : ITEM) : "") + "</html>";
    }
    @BeforeEach void setup() throws Exception {
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + http.getAddress().getPort();
        http.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath(), body;
            if (path.equals("/login/")) body = "<html data-csrf='fixture'>";
            else if (path.equals("/login/login")) { reauthenticated = true; selected = "0"; body = page(); }
            else if (path.equals("/kbase/server")) {
                selections.incrementAndGet();
                if (!failSelection && "srv=1".equals(exchange.getRequestURI().getQuery())) selected = "1";
                body = page();
            } else { reads.incrementAndGet(); body = page(); }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        http.start();
    }
    @AfterEach void close() { http.stop(0); }
    CerberusMarketClient client() { return new CerberusMarketClient(base,"fixture","fixture","1"); }
    @Test void selectsForceSteelBeforeReturningPrices() {
        var client = client();
        var result = client.listings("irtal01").orElseThrow();
        assertEquals(426, result.getFirst().price()); assertEquals(1,selections.get());
        client.listings("irtal01"); assertEquals(1,selections.get());
    }
    @Test void rejectedSelectionIsUnavailableNotEmpty() {
        failSelection=true; assertTrue(client().listings("irtal01").isEmpty());
    }
    @Test void malformedListingIsUnavailableNotEmpty() {
        selected="1"; malformed=true; assertTrue(client().listings("irtal01").isEmpty());
    }
    @Test void genuineEmptyMarketRemainsEmpty() {
        selected="1"; empty=true; assertEquals(0,client().listings("irtal01").orElseThrow().size());
    }
    @Test void nonMarketPageIsUnavailable() {
        selected="1"; missingMarket=true; assertTrue(client().listings("irtal01").isEmpty());
    }
    @Test void rateLimitIsUnavailableAndBacksOff() {
        status=429; var client=client(); assertTrue(client.listings("irtal01").isEmpty());
        int before=reads.get(); assertTrue(client.listings("irtal01").isEmpty()); assertEquals(before,reads.get());
    }
    @Test void reloginReconfirmsServer() {
        loggedOut=true; assertEquals(426,client().listings("irtal01").orElseThrow().getFirst().price());
        assertTrue(reauthenticated); assertEquals(1,selections.get());
    }
}
