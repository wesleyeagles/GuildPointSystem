package com.guild.app.raid;

import com.guild.app.ally.service.BossHpService;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Vida dos PBs ao vivo (/api/pb-live/game): qualquer DLL manda, só quem vê o Mapa Geral lê; um personagem manda rápido. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BossHpTest {
    @Autowired BossHpService hp;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean WebSocketPublisher ws;
    final List<Long> created = new ArrayList<>();
    String adminNick, memberNick;
    String code;

    long member(String nick, String role) {
        long id = jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true) RETURNING id",
            Long.class, nick, role);
        created.add(id);
        return id;
    }
    static String nick(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }

    @BeforeEach void setup() {
        adminNick = nick("Adm");
        member(adminNick, "ADMINISTRADOR");
        memberNick = nick("Memb");
        member(memberNick, "MEMBRO");
        code = String.format("%05X", new Random().nextInt(0xFFFFF));  // cada teste com um boss proprio
    }
    @AfterEach void cleanup() {
        for (long id : created) jdbc.update("DELETE FROM member WHERE id=?", id);
    }

    String line(int serial, long cur, long max, boolean dead) {
        return "R\t" + code + "\t" + serial + "\t6\t100\t-200\t" + cur + "\t" + max + "\t" + (dead ? 1 : 0) + "\t[2]Titi";
    }
    String live(String character) throws Exception {
        return mvc.perform(get("/api/pb-live/game").param("character", character)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
    }
    Optional<String> row(String text) {
        return text.lines().filter(l -> l.startsWith("L\t" + code + "\t")).findFirst();
    }

    @Test void reportWithoutAccountAndLeaderReadsItAtOnce() throws Exception {
        String reply = mvc.perform(post("/api/pb-live/game").param("character", "QualquerAliado").content(line(77, 1200, 3100, false)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals("I\t250\n", reply);
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("L", code, "77", "6", "100", "-200", "1200", "3100", "0"), List.of(f).subList(0, 9));
        assertEquals("[2]Titi", f[10]);
        assertTrue(live(adminNick).startsWith("S\t"), "status da kbase vem junto");
    }

    @Test void plainMemberCannotRead() throws Exception {
        mvc.perform(get("/api/pb-live/game").param("character", memberNick)).andExpect(status().isForbidden());
        mvc.perform(get("/api/pb-live/game").param("character", "Ninguem")).andExpect(status().isForbidden());
    }

    @Test void onlyOneReporterIsFastTheOthersAreBackup() {
        assertEquals("I\t250\n", hp.report("Primeiro", line(5, 3000, 3100, false)));
        assertEquals("I\t1500\n", hp.report("Segundo", line(5, 2990, 3100, false)));
        assertEquals("I\t250\n", hp.report("Primeiro", line(5, 2900, 3100, false)));
    }

    @Test void deathZeroesTheBarAndLateAliveIsIgnored() throws Exception {
        hp.report("A", line(9, 300, 3100, false));
        hp.report("A", line(9, 0, 3100, true) + "\t0");
        hp.report("B", line(9, 250, 3100, false));  // cliente atrasado
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals("0", f[6]);
        assertEquals("1", f[8]);
        // Renasceu (serial novo): vivo de novo.
        hp.report("A", line(10, 3100, 3100, false));
        f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("10", "3100", "0"), List.of(f[2], f[6], f[8]));
    }

    @Test void deathFromOldDllNeverCounts() throws Exception {
        hp.report("B", line(11, 0, 3100, true));  // DLL 1.86.2: sem o boss selecionado, leu vida 0
        assertTrue(row(live(adminNick)).isEmpty(), "sem leitura viva antes: nada de morto");
        hp.report("A", line(11, 2600, 3100, false) + "\t1");
        hp.report("B", line(11, 0, 3100, true));
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("2600", "0"), List.of(f[6], f[8]));
        // A DLL nova so manda morto pelo bit do jogo: vale.
        hp.report("C", line(11, 0, 3100, true) + "\t0");
        f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals("1", f[8]);
    }

    @Test void targetedReaderWinsOverStaleReaders() throws Exception {
        hp.report("Parado", line(12, 3100, 3100, false) + "\t0");
        assertEquals("I\t250\n", hp.report("Mirando", line(12, 2500, 3100, false) + "\t1"));
        // Quem nao esta com o boss selecionado (vida parada em 100%) nao sobrescreve, nem vira o rapido.
        assertEquals("I\t1500\n", hp.report("Parado", line(12, 3100, 3100, false) + "\t0"));
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals("2500", f[6]);
        assertEquals("I\t250\n", hp.report("Mirando", line(12, 2400, 3100, false) + "\t1"));
    }

    @Test void badLinesAreIgnored() throws Exception {
        assertEquals("I\t1500\n", hp.report("A", "R\tZZZ\t1\t6\t0\t0\t1\t2\t0\tx\n" + line(1, 4000, 3100, false) + "\nlixo"));
        assertTrue(row(live(adminNick)).isEmpty());
    }
}
