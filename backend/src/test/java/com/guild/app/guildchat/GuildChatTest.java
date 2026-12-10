package com.guild.app.guildchat;

import com.guild.app.guildchat.service.GuildChatRelay;
import com.guild.app.guildchat.service.GuildChatService;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GuildChatTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired com.guild.app.enemy.service.EnemyRadarService radar;
    @MockitoBean WebSocketPublisher ws;
    final List<Long> created = new ArrayList<>();
    String mainNick, altNick;

    long member(String nick, String status) {
        long id = jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'MEMBRO',?,true) RETURNING id",
            Long.class, nick, status);
        created.add(id);
        return id;
    }
    static String nick(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }

    void allies(String... names) {
        jdbc.update("DELETE FROM enemy_guild");
        long admin = member(nick("Adm"), "APROVADO");
        for (String n : names) jdbc.update("INSERT INTO enemy_guild(name, created_by, ally) VALUES(?, ?, true)", n, admin);
        // A lista fica em cache no radar: tirar e pôr uma guild pela tela limpa; aqui basta recriar o cache.
        org.springframework.test.util.ReflectionTestUtils.setField(radar, "allies", null);
    }

    String exchange(String character, String guild, long after, String body, int expected) throws Exception {
        return mvc.perform(post("/api/guild-chat/game").param("character", character).param("guild", guild)
                .param("after", Long.toString(after)).contentType(new MediaType("text", "plain", java.nio.charset.StandardCharsets.UTF_8))
                .content(body))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }
    static long cursor(String response) { return Long.parseLong(response.split("\n")[0]); }

    @BeforeEach void setup() {
        mainNick = nick("Main");
        altNick = nick("Alt");
        member(mainNick, "APROVADO");
        member(altNick, "APROVADO");
        allies("BlackLisT", "BIackLisT");
    }
    @Autowired com.guild.app.guildchat.service.GuildChatService service;

    @AfterEach void cleanup() {
        // Listas nativas ficam em memória no serviço: sem limpar, valeriam para o próximo teste.
        ((java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(service, "snapshots")).clear();
        jdbc.update("DELETE FROM enemy_guild");
        org.springframework.test.util.ReflectionTestUtils.setField(radar, "allies", null);
        jdbc.update("DELETE FROM member_game_guild WHERE character_name IN (?, ?)", mainNick.toLowerCase(), altNick.toLowerCase());
        for (long id : created) jdbc.update("DELETE FROM member WHERE id=?", id);
    }

    @Test void messageFromOneGuildReachesTheOtherOnly() throws Exception {
        long altCursor = cursor(exchange(altNick, "BIackLisT", 0, "", 200));
        long mainCursor = cursor(exchange(mainNick, "BlackLisT", 0, "", 200));
        exchange(mainNick, "BlackLisT", mainCursor, "[4Knot]" + mainNick + "\tbora CW\n", 200);

        String alt = exchange(altNick, "BIackLisT", altCursor, "", 200);
        assertTrue(alt.contains("[4Knot]" + mainNick + "\tbora CW\n"), alt);
        // Quem escreveu não recebe de volta (já viu no chat da própria guild).
        String main = exchange(mainNick, "BlackLisT", mainCursor, "", 200);
        assertFalse(main.contains("bora CW"), main);
        // Cursor novo: não repete.
        assertFalse(exchange(altNick, "BIackLisT", cursor(alt), "", 200).contains("bora CW"));
    }

    @Test void gameLineWrapIsRemoved() {
        // DLL 1.67.0/1.67.1: a quebra do chat (LF + 12 espaços) chega como 13 espaços.
        assertEquals("esse amuleto de 12% de hp lacrado",
                GuildChatService.clean("esse amuleto de 12% d" + " ".repeat(13) + "e hp lacrado"));
        assertEquals("ab", GuildChatService.clean("a\n" + " ".repeat(12) + "b"));
        assertEquals("a  b", GuildChatService.clean("a  b"));
    }

    @Test void cannotSpeakForSomeoneElse() throws Exception {
        long altCursor = cursor(exchange(altNick, "BIackLisT", 0, "", 200));
        exchange(mainNick, "BlackLisT", 0, altNick + "\tfalso\n[4Knot]Outro\tfalso\n", 200);
        assertFalse(exchange(altNick, "BIackLisT", altCursor, "", 200).contains("falso"));
    }

    @Test void refusesStrangersAndGuildsOutsideTheList() throws Exception {
        String pending = nick("Pend");
        member(pending, "PENDENTE");
        exchange(pending, "BlackLisT", 0, "", 403);
        exchange("SemConta", "BlackLisT", 0, "", 403);
        exchange(mainNick, "OutraGuild", 0, "", 404);
        allies("BlackLisT");  // só uma guild: nada a unificar
        exchange(mainNick, "BlackLisT", 0, "", 404);
    }

    @Test void firstCallAndRestartGiveNoHistory() {
        Instant[] now = {Instant.parse("2026-12-09T12:00:00Z")};
        Clock clock = new Clock() {
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId z) { return this; }
            public Instant instant() { return now[0]; }
        };
        var relay = new GuildChatRelay(clock);
        long start = relay.since("B", 0).cursor();
        assertTrue(start > 0);
        relay.add("A", "x", "antigo");
        assertTrue(relay.since("B", 0).messages().isEmpty());
        long first = relay.since("B", 0).cursor();
        assertEquals(start + 1, first);
        assertTrue(relay.since("B", first + 99).messages().isEmpty());  // site reiniciou: cursor da DLL é maior
        relay.add("A", "x", "novo");
        assertEquals(List.of("novo"), relay.since("B", first).messages().stream().map(GuildChatRelay.Message::text).toList());
        assertTrue(relay.since("A", first).messages().isEmpty());  // a própria guild não recebe
        now[0] = now[0].plus(GuildChatRelay.DELIVER).plusSeconds(1);
        assertTrue(relay.since("B", first).messages().isEmpty());  // atrasado demais
        now[0] = now[0].plus(Duration.ofMinutes(5));
        assertEquals(first + 1, relay.since("B", first + 1).cursor());
    }

    @Test void rosterListsOnlyMembersSeenInTheOtherGuild() throws Exception {
        exchange(mainNick, "BlackLisT", 0, "", 200);
        String before = mvc.perform(get("/api/guild-chat/game/roster").param("character", mainNick).param("guild", "BlackLisT"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(before.contains(altNick), before);   // a DLL do alt ainda não disse a guild dele
        assertFalse(before.contains(mainNick), before);  // a própria guild nunca vem
        exchange(altNick, "BIackLisT", 0, "", 200);
        String after = mvc.perform(get("/api/guild-chat/game/roster").param("character", mainNick).param("guild", "BlackLisT"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(after.contains(altNick + "\t0\t\n"), after);  // sem status recente: offline, sem local
        mvc.perform(get("/api/guild-chat/game/roster").param("character", mainNick).param("guild", "Outra"))
            .andExpect(status().isNotFound());
    }

    String rosterPost(String character, String guild, String body) throws Exception {
        return mvc.perform(post("/api/guild-chat/game/roster").param("character", character).param("guild", guild)
                .contentType(new MediaType("text", "plain", java.nio.charset.StandardCharsets.UTF_8)).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test void nativeListOfOneGuildIsWhatTheOtherSees() throws Exception {
        // A DLL do alt manda a lista inteira do Buddy > Guild do jogo: membros sem conta no site entram também.
        rosterPost(altNick, "BIackLisT", "SemConta\t1\tCora HQ\nOffDude\t0\tOffline\nnome invalido\t1\tX\nSemConta\t0\t\n");
        String main = rosterPost(mainNick, "BlackLisT", "");
        assertTrue(main.contains("SemConta\t1\tCora HQ\n"), main);
        assertTrue(main.contains("OffDude\t0\t\n"), main);  // offline: sem local (o jogo escreve "Offline")
        assertFalse(main.contains("invalido"), main);
        assertEquals(2, main.split("\n").length, main);     // nick repetido entra uma vez
        // A própria guild nunca volta para quem mandou.
        assertFalse(rosterPost(altNick, "BIackLisT", "").contains("SemConta"));
    }
}
