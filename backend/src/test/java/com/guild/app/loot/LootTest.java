package com.guild.app.loot;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.exception.AppException;
import com.guild.app.loot.service.LootService;
import com.guild.app.loot.service.LootService.Kind;
import com.guild.app.loot.service.LootService.Loot;
import com.guild.app.loot.service.LootService.Page;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class LootTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired LootService service;
    @Autowired MemberRepository members;
    @MockitoBean WebSocketPublisher ws;
    String a, b, c;
    long aId;
    static final Instant NOW = Instant.parse("2026-11-17T15:00:00Z");

    long member(String nick) {
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'MEMBRO','APROVADO',true)", nick);
        return jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, nick);
    }
    static String nick(String p) { return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    void at(Instant when) { service.useClock(Clock.fixed(when, ZoneOffset.UTC)); }
    int count() { return jdbc.queryForObject("SELECT count(*) FROM member_loot WHERE member_id=?", Integer.class, aId); }

    @BeforeEach void setup() {
        a = nick("A");
        aId = member(a);
        b = nick("B");
        member(b);
        c = nick("C");
        member(c);
        at(NOW);
    }

    @Test void parsesTheThreeKinds() {
        assertEquals(Optional.of(new Loot("eat", Kind.DROP, "KnightWalker Arm Guard<R-type>", 1)),
            LootService.parse("[300] : eat has acquired KnightWalker Arm Guard<R-type>."));
        assertEquals(Optional.of(new Loot("Juninho", Kind.PARTY, "Type-C Armor Box 40(45)", 1)),
            LootService.parse("[557] : Juninho has obtained 1 Type-C Armor Box 40(45)."));
        assertEquals(Optional.of(new Loot("Coxinha", Kind.PARTY, "Citadel Seal", 12)),
            LootService.parse("Coxinha has obtained 12 Citadel Seal."));
        assertEquals(Optional.of(new Loot("meow", Kind.REWARD, "BD 50-65(55) Reward Box(st 1.2)", 1)),
            LootService.parse("[379] : Compensation item for meow - BD 50-65(55) Reward Box(st 1.2)*"));
        assertTrue(LootService.parse("[55] : Maximum temporary point thst can be obtained from PC cafe is 675 point.").isEmpty());
        assertTrue(LootService.parse("[48] : Gassakerr have logged in.").isEmpty());
        assertTrue(LootService.parse("[1Knot]AAFF : x has acquired y.").isEmpty());
    }

    @Test void keepsOnlyMembersAndMergesSameLineFromOthers() throws Exception {
        String line = "[1] : " + a + " has acquired Smart Intense Hora Staff.\n[2] : stranger has acquired Ether Wing.\n";
        mvc.perform(post("/api/loot/game").param("character", b).content(line))
            .andExpect(status().isOk()).andExpect(content().string("1"));
        // Outro membro viu o mesmo anúncio: não duplica.
        mvc.perform(post("/api/loot/game").param("character", c).content(line))
            .andExpect(status().isOk()).andExpect(content().string("0"));
        assertEquals(1, count());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM member_loot_report r JOIN member_loot l ON l.id=r.loot_id WHERE l.member_id=?",
            Integer.class, aId));
    }

    @Test void sameReporterTwiceIsTwoDrops() {
        String line = a + " has acquired Endurance Intense Azzle Rayment Boots.";
        assertEquals(2, service.ingest(b, line + "\n" + line));
        // O outro membro viu os dois: junta com os dois.
        assertEquals(0, service.ingest(c, line + "\n" + line));
        assertEquals(2, count());
        // Depois da janela, é drop novo.
        at(NOW.plus(LootService.MERGE).plusSeconds(1));
        assertEquals(1, service.ingest(c, line));
        assertEquals(3, count());
    }

    @Test void parsesBoxContentFromTheDll() {
        assertEquals(Optional.of(new Loot("EliDabliu", Kind.BOX, "Red Cartella Emblem(st.1.4)*", 10,
                "BD 50-65(55) Reward Box(st 1.4)")),
            LootService.parse("EliDabliu opened BD 50-65(55) Reward Box(st 1.4) and got 10 Red Cartella Emblem(st.1.4)*"));
        assertEquals(Optional.of(new Loot("Eli", Kind.BOX, "Shard", 4,
                "2x BD 50-65(55) Reward Box(st 1.4) + Big Citadel Reward Box (Cora)(st.1.4)")),
            LootService.parse("Eli opened 2x BD 50-65(55) Reward Box(st 1.4) + Big Citadel Reward Box (Cora)(st.1.4) and got 4 Shard"));
        assertTrue(LootService.parse("Eli opened Box and got 0 Shard").isEmpty());
        assertTrue(LootService.parse("Eli opened Box and got Shard").isEmpty());
    }

    @Test void boxContentOnlyFromTheOwnerAndShowsTheBox() {
        jdbc.update("DELETE FROM member_loot");
        String box = "BD 50-65(55) Reward Box(st 1.4)";
        // Outro membro não manda o conteúdo da caixa de A.
        assertEquals(0, service.ingest(b, a + " opened " + box + " and got 10 Gold"));
        assertEquals(2, service.ingest(a, a + " opened " + box + " and got 10 Gold\n" + a + " opened " + box + " and got 1 Emblem"));
        assertEquals(box, jdbc.queryForObject("SELECT source FROM member_loot WHERE member_id=? AND item='Gold'", String.class, aId));
        String adminNick = nick("Adm");
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'ADMINISTRADOR','APROVADO',true)", adminNick);
        long admin = jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, adminNick);
        MemberPrincipal p = new MemberPrincipal(members.findById(admin).orElseThrow());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        Page page = service.query(a, null, "box", 7, 0, 10);
        assertEquals(2, page.total());
        assertEquals(box, page.items().get(0).source());
        assertEquals("BD 50-55", page.items().get(0).dungeon());
        // Caixa não conta como BD terminada.
        assertTrue(service.dungeons(1).isEmpty());
    }

    @AfterEach void logout() { SecurityContextHolder.clearContext(); }

    @Test void pagesNewestFirst() {
        jdbc.update("DELETE FROM member_loot");
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= 7; i++) lines.append(a).append(" has acquired Item ").append(i).append(".\n");
        assertEquals(7, service.ingest(b, lines.toString()));
        String adminNick = nick("Adm");
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'ADMINISTRADOR','APROVADO',true)", adminNick);
        long admin = jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, adminNick);
        MemberPrincipal p = new MemberPrincipal(members.findById(admin).orElseThrow());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        Page first = service.query(a, null, null, 7, 0, 3);
        assertEquals(7, first.total());
        assertEquals(3, first.items().size());
        assertEquals("Item 7", first.items().get(0).item());  // mesmo horário: o id maior vem primeiro
        Page last = service.query(a, null, "drop", 7, 2, 3);
        assertEquals(1, last.items().size());
        assertEquals("Item 1", last.items().get(0).item());
        assertEquals(0, service.query(a, "nada", null, 7, 0, 3).total());
    }

    @Test void dungeonFromRewardName() {
        assertEquals("Mid Citadel", LootService.dungeon("Mid Citadel Reward Box (Cora)(st.1.x)"));
        assertEquals("BD 50-55", LootService.dungeon("BD 50-65(55) Reward Box(st 1.x)"));
        assertEquals("BD 50-55", LootService.dungeon("BD 52-65(55)+ Reward Box(st 2.2)"));
        assertEquals("Big Citadel", LootService.dungeon("Hora DarkHall Double Reward Box (Big Citadel) [Lv50"));
        assertEquals("Big Citadel", LootService.dungeon("HDH Reward Box 1 Phase"));
        assertEquals("Small Citadel", LootService.dungeon("Dark Hall BD (Small Citadel) Reward Box [Cora"));
        assertEquals("Hell Forge", LootService.dungeon("Hell Forge Reward Box 1 Phase"));
        assertEquals("Elf Hall", LootService.dungeon("Elf Hall Reward Box"));
        assertEquals("BD 36-45", LootService.dungeon("BD 36-45 Reward Box (Cora)"));
        assertNull(LootService.dungeon("Talic Reward Box [Common]"));
    }

    @Test void dungeonsPerBrasiliaDay() {
        jdbc.update("DELETE FROM member_loot");
        // 02:30 UTC de 17/11 ainda é 16/11 em Brasília.
        at(Instant.parse("2026-11-17T02:30:00Z"));
        service.ingest(b, "Compensation item for " + a + " - BD 50-65(55) Reward Box(st 1.2)*");
        at(NOW);
        service.ingest(b, "Compensation item for " + a + " - Mid Citadel Reward Box (Cora)(st.1.x)*");
        at(NOW.plusSeconds(3600));
        service.ingest(b, "Compensation item for " + a + " - Mid Citadel Reward Box (Cora)(st.1.x)*\n"
            + "Compensation item for " + a + " - Talic Reward Box [Common]*\n"
            + a + " has acquired Not A Reward.");
        String adminNick = nick("Adm");
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'ADMINISTRADOR','APROVADO',true)", adminNick);
        long admin = jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, adminNick);
        MemberPrincipal p = new MemberPrincipal(members.findById(admin).orElseThrow());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));

        var today = service.dungeons(1);
        assertEquals(2, today.size());
        assertEquals("Mid Citadel", today.get(0).dungeon());
        assertEquals(2, today.get(0).runs());  // uma hora entre as duas: duas vezes
        assertEquals(2, today.get(0).rewards());
        assertEquals(java.time.LocalDate.parse("2026-11-17"), today.get(0).day());
        assertEquals("Outra", today.get(1).dungeon());

        var twoDays = service.dungeons(2);
        assertEquals(3, twoDays.size());
        assertEquals("BD 50-55", twoDays.get(2).dungeon());
        assertEquals(java.time.LocalDate.parse("2026-11-16"), twoDays.get(2).day());
    }

    @Test void boxesOfOneRunCountOnce() {
        jdbc.update("DELETE FROM member_loot");
        String box = "Compensation item for " + a + " - BD 50-65(55) Reward Box(st 1.x)*";
        // Fim da BD Epic: caixa da BD, das 2 quests e do Epic, em poucos minutos.
        service.ingest(b, box);
        at(NOW.plusSeconds(60));
        service.ingest(b, box + "\n" + box);
        at(NOW.plusSeconds(5 * 60));
        service.ingest(b, box);
        // Outra vez na mesma BD, 40 min depois.
        at(NOW.plusSeconds(45 * 60));
        service.ingest(b, box);
        String adminNick = nick("Adm");
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'ADMINISTRADOR','APROVADO',true)", adminNick);
        long admin = jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, adminNick);
        MemberPrincipal p = new MemberPrincipal(members.findById(admin).orElseThrow());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        var rows = service.dungeons(1);
        assertEquals(1, rows.size());
        assertEquals(2, rows.get(0).runs());
        assertEquals(5, rows.get(0).rewards());
    }

    @Test void rejectsUnknownReporter() {
        AppException e = assertThrows(AppException.class, () -> service.ingest("ninguem" + UUID.randomUUID(), a + " has acquired X."));
        assertEquals(403, e.getStatus().value());
    }
}
