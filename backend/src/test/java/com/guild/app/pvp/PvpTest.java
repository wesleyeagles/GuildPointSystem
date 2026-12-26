package com.guild.app.pvp;

import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.pvp.service.PvpService;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PvpTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired PvpService service;
    @MockitoSpyBean EnemyRadarService radar;
    @MockitoBean WebSocketPublisher ws;
    /** CW2 (14h de Moscou = 11h UTC) começou há 4 h. */
    static final Instant NOW = Instant.parse("2026-12-24T15:00:00Z");
    String a, b;

    String member(String p) {
        String nick = p + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'MEMBRO','APROVADO',true)", nick);
        return nick;
    }
    void at(Instant t) { service.useClock(Clock.fixed(t, ZoneOffset.UTC)); }
    static String line(String kind, int age, String other, String guild) {
        return kind + "\t" + age + "\t" + other + "\t" + guild + "\tOurs\tCrag Mind Field\n";
    }
    List<String> rows(String kind, String period) {
        return service.board(a, period).lines().filter(l -> l.startsWith(kind + "\t")).toList();
    }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM pvp_kill");
        a = member("A");
        b = member("B");
        at(NOW);
    }
    @AfterEach void reset() { service.useClock(Clock.systemUTC()); }

    @Test void killAndDeathGoToTheRankings() throws Exception {
        mvc.perform(post("/api/pvp/game").param("character", a).content(line("K", 5, "Judas", "Betrayed")))
            .andExpect(status().isOk()).andExpect(content().string("1"));
        assertEquals(1, service.ingest(b, line("D", 0, "Judas", "Betrayed")));
        mvc.perform(get("/api/pvp/game").param("character", a)).andExpect(status().isOk());
        assertEquals(List.of("K\t" + a + "\t1\t0"), rows("K", "today"));
        assertEquals(List.of("S\t" + b + "\t1\t0"), rows("S", "today"));
        assertEquals(List.of(
            "H\t" + NOW.getEpochSecond() + "\tJudas\tBetrayed\t" + b + "\tOurs\tCrag Mind Field\t2",
            "H\t" + (NOW.getEpochSecond() - 5) + "\t" + a + "\tOurs\tJudas\tBetrayed\tCrag Mind Field\t1"), rows("H", "today"));
    }

    @Test void friendlyFireIsOneHistoryRowOnly() {
        assertEquals(1, service.ingest(a, line("K", 0, b, "Ours")));
        assertEquals(0, service.ingest(b, line("D", 2, a, "Ours")));
        assertTrue(rows("K", "today").isEmpty());
        assertTrue(rows("S", "today").isEmpty());
        assertEquals(1, rows("H", "today").size());
        assertTrue(rows("H", "today").get(0).endsWith("\t7"));
    }

    @Test void allyGuildIsFriendly() {
        doReturn(List.of("Ally")).when(radar).allyNames();
        service.ingest(a, line("K", 0, "SomeAlly", "Ally"));
        assertTrue(rows("K", "today").isEmpty());
        assertTrue(rows("H", "today").get(0).endsWith("\t5"));
    }

    @Test void sameVictimWithinThreeMinutesCountsOnce() {
        service.ingest(a, line("K", 0, "Judas", "Betrayed"));
        at(NOW.plusSeconds(120));
        service.ingest(a, line("K", 0, "Judas", "Betrayed"));
        assertEquals(List.of("K\t" + a + "\t1\t0"), rows("K", "today"));
        assertEquals(2, rows("H", "today").size());
        at(NOW.plusSeconds(200));
        service.ingest(a, line("K", 0, "judas", "Betrayed"));
        assertEquals(List.of("K\t" + a + "\t2\t0"), rows("K", "today"));
    }

    @Test void repeatedSendAndLateKillerDoNotDuplicate() {
        assertEquals(1, service.ingest(a, line("K", 1, "Judas", "Betrayed")));
        assertEquals(0, service.ingest(a, line("K", 3, "Judas", "Betrayed")));
        // A vítima não soube quem foi; o matador (membro) chega depois e completa a linha.
        assertEquals(1, service.ingest(b, line("D", 0, "", "")));
        assertEquals(1, rows("S", "today").size());
        assertEquals(0, service.ingest(a, line("K", 1, b, "Ours")));
        assertTrue(rows("S", "today").isEmpty());
        assertEquals(2, rows("H", "today").size());
    }

    @Test void periodsAndLastCw() {
        service.ingest(a, line("K", 0, "Now", "Betrayed"));                         // 15:00 UTC
        jdbc.update("UPDATE pvp_kill SET occurred_at=?", java.sql.Timestamp.from(NOW.minus(Duration.ofDays(3))));
        service.ingest(a, line("K", 0, "Other", "Betrayed"));
        assertEquals(1, rows("H", "today").size());
        assertEquals(2, rows("H", "week").size());
        assertEquals(2, rows("H", "month").size());
        // A CW2 fechou às 12:00 UTC: a kill das 15:00 fica fora, uma das 11:30 entra.
        jdbc.update("DELETE FROM cw_session WHERE cw_date='2026-12-24' AND cw_slot=2");
        jdbc.update("INSERT INTO cw_session(cw_date,cw_slot,ended_at) VALUES('2026-12-24',2,'2026-12-24T12:00:00Z')");
        assertTrue(rows("H", "cw").isEmpty());
        at(Instant.parse("2026-12-24T11:30:00Z"));
        service.ingest(a, line("K", 0, "InCw", "Betrayed"));
        at(NOW);
        assertEquals(1, rows("K", "cw").size());
    }

    @Test void killfeedHasRecentKillsWithRaceAndMap() throws Exception {
        service.ingest(a, line("K", 7, "Judas", "Betrayed").replace("\n", "\t2\t4\n"));
        service.ingest(b, line("D", 2, "", "").replace("\n", "\t2\t0\n"));     // matador desconhecido: fora do feed
        service.ingest(b, line("K", 0, "Old", "Betrayed"));                     // DLL 2.0.0, sem a raça
        List<String> feed = service.feed(a).lines().map(l -> l.substring(l.indexOf('\t') + 1)).toList();
        assertEquals(List.of("7\t" + a + "\t2\tJudas\t4\tCrag Mind Field\t1",
            "0\t" + b + "\t0\tOld\t0\tCrag Mind Field\t1"), feed);
        // A outra ponta completa a linha: agora entra, com a raça.
        service.ingest(a, line("K", 2, b, "Ours").replace("\n", "\t2\t2\n"));
        assertTrue(service.feed(a).contains("\t2\t" + a + "\t2\t" + b + "\t2\tCrag Mind Field\t7\n"));
        at(NOW.plusSeconds(90));
        assertEquals("", service.feed(a));
        mvc.perform(get("/api/pvp/game/feed").param("character", a)).andExpect(status().isOk());
        mvc.perform(get("/api/pvp/game/feed").param("character", "nobodyhere")).andExpect(status().isForbidden());
        mvc.perform(get("/api/shout/game").param("character", a)).andExpect(header().exists(PvpService.VERSION_HEADER));
        // A DLL 2.2.2-2.3.1 ainda pergunta na rota da antiga seta de marcação; 204 = nenhuma seta.
        for (String url : List.of("/api/pvp/game/version", "/api/marker/game"))
            mvc.perform(get(url).param("character", a)).andExpect(status().isNoContent())
                .andExpect(header().string(PvpService.VERSION_HEADER, Long.toString(service.version())));
    }

    @Test @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void versionMovesOnlyWithSomethingNew() {
        long before = service.version();
        try {
            service.ingest(a, line("K", 0, "Judas", "Betrayed"));
            assertEquals(before + 1, service.version());
            service.ingest(a, line("K", 1, "Judas", "Betrayed"));  // reenvio
            assertEquals(before + 1, service.version());
        } finally {  // sem a transação do teste, limpa na mão
            jdbc.update("DELETE FROM pvp_kill");
            jdbc.update("DELETE FROM member WHERE nickname IN (?,?)", a, b);
        }
    }

    @Test void refusesStrangersAndBadLines() throws Exception {
        mvc.perform(post("/api/pvp/game").param("character", "nobodyhere").content(line("K", 0, "X", "")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/pvp/game").param("character", "nobodyhere")).andExpect(status().isForbidden());
        mvc.perform(get("/api/pvp/game").param("character", a).param("period", "year")).andExpect(status().isBadRequest());
        assertEquals(0, service.ingest(a, "K\t1\tJudas\n" + line("X", 1, "Judas", "") + line("K", 99999, "Judas", "")
            + line("K", 0, "", "") + line("K", 0, a, "")));
    }
}
