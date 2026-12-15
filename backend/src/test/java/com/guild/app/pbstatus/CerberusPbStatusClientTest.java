package com.guild.app.pbstatus;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Como em prod (15/12/2026): a escolha do servidor manda (303) para a pagina inicial, que barra o IP com 403. */
class CerberusPbStatusClientTest {
    HttpServer http;
    String base, selected = "1";
    int pbStatus = 200;
    AtomicInteger selections = new AtomicInteger(), homes = new AtomicInteger();

    String page() {
        return "<html><select name='srv'><option value=\"" + selected + "\" selected=\"selected\">server</option></select>"
            + "<table class='dataList-table'></table></html>";
    }

    @BeforeEach void setup() throws Exception {
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + http.getAddress().getPort();
        http.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int status;
            String body;
            if (path.equals("/kbase/server")) {
                selections.incrementAndGet();
                if ("srv=1".equals(exchange.getRequestURI().getQuery())) selected = "1";
                exchange.getResponseHeaders().add("Location", base + "/");
                status = 303;
                body = "";
            } else if (path.equals("/kbase/pb/")) {
                status = pbStatus;
                body = page();
            } else {
                homes.incrementAndGet();
                status = 403;
                body = "forbidden";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        http.start();
    }
    @AfterEach void close() { http.stop(0); }

    @Test void alreadyOnForceSteelReadsWithoutChoosing() {
        var client = new CerberusPbStatusClient(base, "1");
        assertTrue(client.page().isPresent());
        assertEquals(0, selections.get());
        assertEquals(0, homes.get());
    }

    @Test void otherServerChoosesWithoutFollowingToTheForbiddenHome() {
        selected = "2";
        var client = new CerberusPbStatusClient(base, "1");
        assertTrue(client.page().isPresent());
        assertEquals(1, selections.get());
        assertEquals(0, homes.get());
    }

    @Test void blockedPageIsUnavailable() {
        pbStatus = 403;
        assertTrue(new CerberusPbStatusClient(base, "1").page().isEmpty());
    }
}
