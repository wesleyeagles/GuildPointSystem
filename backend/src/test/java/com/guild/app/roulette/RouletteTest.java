package com.guild.app.roulette;

import com.guild.app.common.exception.AppException;
import com.guild.app.roulette.service.RouletteService;
import com.guild.app.roulette.service.RouletteService.NewRoulette;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RouletteTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired RouletteService service;
    @MockitoBean WebSocketPublisher ws;
    String leader, admin, a, b;
    long leaderId, adminId, aId, bId;
    static final Instant NOW = Instant.parse("2026-11-17T15:00:00Z");

    long member(String nick, String role) {
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true)", nick, role);
        return jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, nick);
    }
    static String nick(String p) { return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    void at(Instant when) { service.useClock(Clock.fixed(when, ZoneOffset.UTC)); }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM roulette");
        jdbc.update("UPDATE member SET role='ADMINISTRADOR' WHERE role='LIDER'");  // só pode haver um Líder
        leader = nick("Ldr");
        leaderId = member(leader, "LIDER");
        admin = nick("Adm");
        adminId = member(admin, "ADMINISTRADOR");
        a = nick("Aaa");
        aId = member(a, "MEMBRO");
        b = nick("Bbb");
        bId = member(b, "MEMBRO");
        at(NOW);
    }

    MvcResult game(String character) throws Exception {
        return mvc.perform(get("/api/roulettes/game").param("character", character)).andReturn();
    }

    int spin(String character, String body) throws Exception {
        return mvc.perform(post("/api/roulettes/game").param("character", character).contentType("text/plain;charset=UTF-8")
            .content(body.getBytes(StandardCharsets.UTF_8))).andReturn().getResponse().getStatus();
    }

    @Test void onlyAdminOrLeaderCreates() throws Exception {
        String body = "Arma +7\n" + aId + "," + bId + "\n" + adminId;
        assertEquals(403, spin(a, body));
        assertEquals(403, spin("ninguem", body));
        assertEquals(403, mvc.perform(get("/api/roulettes/game/members").param("character", a)).andReturn().getResponse().getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM roulette", Integer.class));
        assertEquals(204, spin(leader, body));
    }

    @Test void listsMembersToChooseMarkingWhoAsks() throws Exception {
        String lines = mvc.perform(get("/api/roulettes/game/members").param("character", admin)).andReturn()
            .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(lines.contains(adminId + "\t1\t" + admin + "\n"), lines);
        assertTrue(lines.contains(aId + "\t0\t" + a + "\n"), lines);
    }

    @Test void gameRequestPicksEntriesAndViewers() throws Exception {
        assertEquals(400, spin(admin, "Arma"));
        assertEquals(400, spin(admin, "Arma\n1,x\nALL"));
        assertEquals(400, spin(admin, "Arma\n" + aId + "," + bId + "\n"));  // ninguém vê
        assertEquals(204, spin(admin, "Poção rara\n" + aId + "," + bId + "\nALL"));
        assertTrue(game(a).getResponse().getContentAsString(StandardCharsets.UTF_8).contains("\tPoção rara\n" + a + "\n" + b + "\n"));
        assertEquals(409, spin(admin, "Outra\n" + aId + "," + bId + "\nALL"));
    }

    @Test void validatesPrizeAndEntries() {
        assertThrows(AppException.class, () -> service.create(new NewRoulette("  ", List.of(aId, bId), List.of(adminId), false), admin));
        assertThrows(AppException.class, () -> service.create(new NewRoulette("x".repeat(61), List.of(aId, bId), List.of(adminId), false), admin));
        // Repetido conta uma vez: só um membro.
        assertThrows(AppException.class, () -> service.create(new NewRoulette("Arma", List.of(aId, aId), List.of(adminId), false), admin));
        assertThrows(AppException.class, () -> service.create(new NewRoulette("Arma", List.of(aId, 999_999_999L), List.of(adminId), false), admin));
    }

    @Test void drawsWinnerAndLogsIt() {
        service.useDraw(new Random(1) { @Override public int nextInt(int bound) { return 1; } });
        long id = service.create(new NewRoulette("  Arma\t+7\n PvP ", List.of(aId, bId), List.of(), true), leader);
        assertEquals("Arma +7 PvP", jdbc.queryForObject("SELECT prize FROM roulette WHERE id=?", String.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT winner_index FROM roulette WHERE id=?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE type='ROULETTE_SPUN' AND target_id=?", Integer.class, bId));
    }

    @Test void oneAtATime() {
        service.create(new NewRoulette("Um", List.of(aId, bId), List.of(adminId), false), admin);
        AppException e = assertThrows(AppException.class,
            () -> service.create(new NewRoulette("Dois", List.of(aId, bId), List.of(adminId), false), admin));
        assertEquals(409, e.getStatus().value());
        at(NOW.plus(RouletteService.SHOWN).plusSeconds(1));
        assertDoesNotThrow(() -> service.create(new NewRoulette("Dois", List.of(aId, bId), List.of(adminId), false), admin));
    }

    @Test void gameShowsOnlyToChosenViewers() throws Exception {
        service.useDraw(new Random(1) { @Override public int nextInt(int bound) { return 0; } });
        long id = service.create(new NewRoulette("Capa rara", List.of(aId, bId, leaderId), List.of(leaderId, bId), false), admin);
        at(NOW.plusMillis(1500));
        MvcResult r = game(leader);
        assertEquals(200, r.getResponse().getStatus());
        assertEquals(id + "\t1500\t7000\t10000\t12000\t0\tCapa rara\n" + a + "\n" + b + "\n" + leader + "\n",
            r.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(200, game(b).getResponse().getStatus());
        assertEquals(204, game(a).getResponse().getStatus());  // participa, mas não foi escolhido para ver
        assertEquals(204, game("ninguem").getResponse().getStatus());
        at(NOW.plus(RouletteService.SHOWN).plusMillis(1));
        assertEquals(204, game(leader).getResponse().getStatus());
    }

    @Test void needsSomeoneToWatch() {
        AppException e = assertThrows(AppException.class,
            () -> service.create(new NewRoulette("Arma", List.of(aId, bId), List.of(), false), admin));
        assertEquals(400, e.getStatus().value());
    }

    @Test void gameShowsToEveryoneWhenOpen() throws Exception {
        service.create(new NewRoulette("Todos", List.of(aId, bId), List.of(), true), admin);
        assertEquals(200, game(a).getResponse().getStatus());
        assertEquals(200, game(leader).getResponse().getStatus());
    }
}
