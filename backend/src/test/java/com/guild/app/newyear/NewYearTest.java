package com.guild.app.newyear;

import com.guild.app.resource.service.ResourceSpawnService;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Evento de Ano Novo: páginas reais do /tree (22/12/2026), leitura pela DLL, seção da ampulheta, mobs ao vivo, quests. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NewYearTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NewYearService service;
    @Autowired NewYearQuestService quests;
    @Autowired EventMobService eventMobs;
    @Autowired ResourceSpawnService resources;
    @MockitoBean WebSocketPublisher ws;

    String character;
    NewYearService target;

    static String page(String name) throws IOException {
        try (var in = NewYearTest.class.getResourceAsStream("/newyear/" + name + ".html")) {
            return new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @BeforeEach
    void setup() {
        character = "Ny" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,?,true)", character, "MEMBRO", "APROVADO");
        target = AopTestUtils.getTargetObject(service);
        target.clock = Clock.fixed(Instant.parse("2026-12-23T15:00:00Z"), ZoneOffset.UTC);
        eventMobs.clear();
    }

    @Test
    void parsesTheRealPages() throws IOException {
        String dec = page("dec1"), day = page("day1"), top = page("top1");
        assertTrue(NewYearPages.isPage(dec, NewYearPages.Kind.DECORATION, 1));
        assertFalse(NewYearPages.isPage(dec, NewYearPages.Kind.DECORATION, 0));
        assertTrue(NewYearPages.isPage(day, NewYearPages.Kind.DAY, 1));
        assertFalse(NewYearPages.isPage(day, NewYearPages.Kind.TOP, 1));
        assertTrue(NewYearPages.isPage(top, NewYearPages.Kind.TOP, 1));
        assertFalse(NewYearPages.isPage("<html>403</html>", NewYearPages.Kind.DAY, 1));

        var decorations = NewYearPages.decorations(dec);
        assertEquals(3, decorations.size());
        assertEquals(new NewYearPages.Decoration(0, 1, 115, 22500), decorations.get(0));
        assertEquals(new NewYearPages.Decoration(1, 1, 77, 22500), decorations.get(1));
        assertEquals(new NewYearPages.Decoration(2, 1, 59, 22500), decorations.get(2));

        var board = NewYearPages.board(day);
        assertEquals(3, board.size());
        assertEquals(new NewYearPages.Entry(1, "booyaka", 23), board.get(0).get(0));
        assertEquals(new NewYearPages.Entry(2, "Fudoteki", 13), board.get(0).get(1));
        assertEquals(41, board.get(0).size());  // a página lista todos, não só os 30 do bônus
        assertEquals(15, board.get(1).size());
        assertEquals(16, board.get(2).size());
    }

    @Test
    void dllReadsThePageAndTheHourglassShowsIt() throws Exception {
        // A página dos enfeites da Cora é a mais velha: vai para este personagem.
        String code = service.claimRelay(character, c -> true).orElseThrow();
        // Outro personagem logo depois: nada (uma página por minuto no total).
        assertTrue(service.claimRelay("Outro" + character, c -> true).isEmpty());
        var kind = NewYearPages.Kind.values()[Integer.parseInt(code) / 3];
        String html = page(kind == NewYearPages.Kind.DECORATION ? "dec1" : kind == NewYearPages.Kind.DAY ? "day1" : "top1");
        // Página errada para o pedido não serve.
        assertFalse(service.acceptRelay(character, Integer.parseInt(code), "<html>bloqueado</html>"));
        mvc.perform(post("/api/new-year/game/page").param("character", character).param("p", code)
                .contentType("text/plain").content(html)).andExpect(status().isNoContent());
        // Quem não foi escolhido: 409.
        mvc.perform(post("/api/new-year/game/page").param("character", "Outro" + character).param("p", code)
                .contentType("text/plain").content(html)).andExpect(status().isConflict());

        // As outras páginas, um minuto depois de cada.
        for (int i = 1; i < target.pages.size(); i++) {
            target.clock = Clock.offset(target.clock, java.time.Duration.ofMinutes(6));
            String next = service.claimRelay("P" + i + character, c -> true).orElseThrow();
            var k = NewYearPages.Kind.values()[Integer.parseInt(next) / 3];
            int race = Integer.parseInt(next) % 3;
            if (race != 1) continue;  // as fixtures são da Cora
            assertTrue(service.acceptRelay("P" + i + character, Integer.parseInt(next),
                    page(k == NewYearPages.Kind.DECORATION ? "dec1" : k == NewYearPages.Kind.DAY ? "day1" : "top1")));
        }

        String text = mvc.perform(get("/api/new-year/game").param("character", character))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(text.contains("L\t0\tToys\tNv 1/5 · 115/22.500\n"), text);
        assertTrue(text.contains("Você: fora do top 30 do dia"), text);
        assertTrue(text.contains("Reset da quest diária") && text.contains("Árvore dos Coras") && text.contains("Para entrar:") && !text.contains("precisa T"), text);

        // English Player: em inglês.
        jdbc.update("UPDATE member SET english_player=true WHERE nickname=?", character);
        var language = AopTestUtils.<com.guild.app.shout.service.GameLanguage>getTargetObject(
                org.springframework.test.util.ReflectionTestUtils.getField(target, "language"));
        language.forget();
        text = mvc.perform(get("/api/new-year/game").param("character", character))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(text.contains("Lv 1/5"), text);
        assertTrue(text.contains("Daily quest reset"), text);

        mvc.perform(get("/api/new-year/game").param("character", "ninguem")).andExpect(status().isForbidden());
    }

    @Test
    void eventMobsAreLiveAndNeverResourceDots() {
        String body = "S\t11\t100\t200\t[A3] Strong Snowman\nS\t12\t110\t210\t[A1] Weak Snowman\nS\t13\t0\t0\tMini-Tree:StarRemnants\n";
        String response = resources.game(character, 10, 0, body, true);
        assertTrue(response.startsWith("A\t0\n"), response);
        assertTrue(response.contains("E\t100\t200\t3\t0\t[A3] Strong Snowman\n"), response);
        assertTrue(response.contains("\t5\t0\tMini-Tree:StarRemnants\n"), response);
        assertFalse(response.contains("Weak Snowman"), response);  // GR1 não vai para o jogo
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM resource_spawn WHERE mob_name LIKE '%Snowman%' OR mob_name LIKE 'Mini-Tree%'", Integer.class));
        // DLL antiga (sem ev=1): nada muda para ela.
        assertEquals("A\t0\n", resources.game(character, 10, 0, "", false));
        // Morreu: sai.
        response = resources.game(character, 10, 0, "D\t11\t[A3] Strong Snowman\n", true);
        assertFalse(response.contains("Strong Snowman"), response);
        assertEquals(3, EventMobService.grade("[E3] Strong Elf"));
        assertEquals(0, EventMobService.grade("[E3]Cremul Veteran"));
        assertEquals(EventMobService.TREE, EventMobService.grade("Tree with Garlands"));
    }

    @Test
    void memberNearAnEmptySpotErasesTheGhostMob() {
        EventMobService mobs = new EventMobService();
        Instant t0 = Instant.parse("2026-12-23T20:00:00Z");
        mobs.clock = Clock.fixed(t0, ZoneOffset.UTC);
        mobs.seen(21, "[A3] Strong Snowman", 1000, 2000);   // objeto velho no cliente de alguém
        mobs.seen(22, "[A3] Strong Snowman", 5000, 5000);   // outro, longe
        mobs.seen(23, "Mini-Tree:ToysRemnants", 1050, 2050);
        mobs.clock = Clock.fixed(t0.plusSeconds(10), ZoneOffset.UTC);
        mobs.absent("[A3] Strong Snowman", 1100, 2100);       // membro parado ali não vê nada
        mobs.absent("Mini-Tree:ToysRemnants", 1100, 2100);
        String lines = mobs.lines();
        assertFalse(lines.contains("E\t1000\t2000"), lines);
        assertFalse(lines.contains("Mini-Tree"), lines);
        assertTrue(lines.contains("E\t5000\t5000"), lines);   // o de longe fica
        // O fantasma continua chegando parado no mesmo lugar: ignorado por 10 min.
        mobs.clock = Clock.fixed(t0.plusSeconds(40), ZoneOffset.UTC);
        mobs.seen(21, "[A3] Strong Snowman", 1000, 2000);
        assertFalse(mobs.lines().contains("E\t1000\t2000"));
        // Mexeu (vivo de verdade): volta na hora.
        mobs.seen(21, "[A3] Strong Snowman", 1300, 2000);
        assertTrue(mobs.lines().contains("E\t1300\t2000"));
        // Recém-mandado (menos de 2 s): a linha H não apaga (pode ser o membro que acabou de ver).
        mobs.absent("[A3] Strong Snowman", 1300, 2000);
        assertTrue(mobs.lines().contains("E\t1300\t2000"));
    }

    @Test
    void questsCountAndGivePointsUpToTheCap() throws Exception {
        long before = jdbc.queryForObject("SELECT points FROM member WHERE nickname=?", Long.class, character);
        // Desligado: só conta.
        mvc.perform(post("/api/new-year/game/quest").param("character", character).contentType("text/plain").content("Q\t2\t1\n"))
                .andExpect(status().isOk());
        assertEquals(before, jdbc.queryForObject("SELECT points FROM member WHERE nickname=?", Long.class, character));
        jdbc.update("UPDATE new_year_config SET quest_points=2, daily_cap=3 WHERE id=1");
        quests.record(character, "Q\t2\t1\nQ\t3\t9\nX\tlixo\n");  // 1 + 3 (máximo por linha) = 4 quests, 8 pts, limite 3
        var member = quests.member(character).orElseThrow();
        assertEquals(new NewYearQuestService.Today(5, 3), quests.today(member));
        assertEquals(before + 3, jdbc.queryForObject("SELECT points FROM member WHERE nickname=?", Long.class, character));
        quests.record(character, "Q\t1\t1\n");
        assertEquals(new NewYearQuestService.Today(6, 3), quests.today(member));
        mvc.perform(post("/api/new-year/game/quest").param("character", "ninguem").contentType("text/plain").content("Q\t1\t1\n"))
                .andExpect(status().isForbidden());
    }
}
