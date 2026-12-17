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
    /** Com o boss selecionado (a vida vale). */
    String aim(int serial, long cur, long max) { return line(serial, cur, max, false) + "\t1"; }
    /** Vivo sem estar selecionado (DLL 1.90.0): so presenca. */
    String seen(int serial, long max) { return line(serial, 0, max, false) + "\t0"; }
    String live(String character) throws Exception {
        return mvc.perform(get("/api/pb-live/game").param("character", character)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
    }
    String liveV2(String character) throws Exception {
        return mvc.perform(get("/api/pb-live/game").param("character", character).param("v", "2")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
    }
    Optional<String> row(String text) {
        return text.lines().filter(l -> l.startsWith("L\t" + code + "\t")).findFirst();
    }

    @Test void reportWithoutAccountAndLeaderReadsItAtOnce() throws Exception {
        String reply = mvc.perform(post("/api/pb-live/game").param("character", "QualquerAliado").content(aim(77, 1200, 3100)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals("I\t250\n", reply);
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("L", code, "77", "6", "100", "-200", "1200", "3100", "0"), List.of(f).subList(0, 9));
        assertEquals("[2]Titi", f[10]);
        assertEquals(11, f.length, "DLL antiga: 11 colunas");
        assertTrue(live(adminNick).startsWith("S\t"), "status da kbase vem junto");
        f = row(liveV2(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(12, f.length);
        assertTrue(Long.parseLong(f[11]) >= 0, "idade da vida lida");
    }

    @Test void plainMemberCannotRead() throws Exception {
        mvc.perform(get("/api/pb-live/game").param("character", memberNick)).andExpect(status().isForbidden());
        mvc.perform(get("/api/pb-live/game").param("character", "Ninguem")).andExpect(status().isForbidden());
    }

    @Test void onlyOneReporterIsFastTheOthersAreBackup() {
        assertEquals("I\t250\n", hp.report("Primeiro", aim(5, 3000, 3100)));
        assertEquals("I\t1500\n", hp.report("Segundo", aim(5, 2990, 3100)));
        assertEquals("I\t250\n", hp.report("Primeiro", aim(5, 2900, 3100)));
    }

    @Test void deathZeroesTheBarAndLateAliveIsIgnored() throws Exception {
        hp.report("A", aim(9, 300, 3100));
        hp.report("A", line(9, 0, 3100, true) + "\t0");
        hp.report("B", aim(9, 250, 3100));  // cliente atrasado
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals("0", f[6]);
        assertEquals("1", f[8]);
        // Renasceu (serial novo): vivo de novo.
        hp.clock = java.time.Clock.offset(java.time.Clock.systemUTC(), java.time.Duration.ofSeconds(11));
        hp.report("A", aim(10, 3100, 3100));
        hp.clock = java.time.Clock.systemUTC();
        f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("10", "3100", "0"), List.of(f[2], f[6], f[8]));
    }

    @Test void deathFromOldDllNeverCounts() throws Exception {
        hp.report("B", line(11, 0, 3100, true));  // DLL 1.86.2: sem o boss selecionado, leu vida 0
        assertTrue(row(live(adminNick)).isEmpty(), "sem leitura viva antes: nada de morto");
        hp.report("A", aim(11, 2600, 3100));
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
        assertEquals("I\t250\n", hp.report("Mirando", aim(12, 2500, 3100)));
        // Quem nao esta com o boss selecionado (vida parada em 100%) nao sobrescreve, nem vira o rapido.
        assertEquals("I\t1500\n", hp.report("Parado", line(12, 3100, 3100, false) + "\t0"));
        String[] f = row(live(adminNick)).orElseThrow().split("\t", -1);
        assertEquals("2500", f[6]);
        assertEquals("I\t250\n", hp.report("Mirando", aim(12, 2400, 3100)));
    }

    @Test void presenceKeepsTheLastHpForHours() throws Exception {
        // Visto vivo, ninguem leu a vida: v2 = vida desconhecida (-1); DLL antiga = barra cheia.
        hp.report("Perto", seen(20, 3100));
        String[] f = row(liveV2(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("0", "0", "-1"), List.of(f[6], f[8], f[11]));
        assertEquals("3100", row(live(adminNick)).orElseThrow().split("\t", -1)[6]);
        hp.report("Mirando", aim(20, 1800, 3100));
        // 3 h depois so presenca: continua vivo, com a ultima vida lida (e a idade dela).
        hp.clock = java.time.Clock.offset(java.time.Clock.systemUTC(), java.time.Duration.ofHours(3));
        hp.report("Perto", seen(20, 3100));
        f = row(liveV2(adminNick)).orElseThrow().split("\t", -1);
        hp.clock = java.time.Clock.systemUTC();
        assertEquals(List.of("1800", "0"), List.of(f[6], f[8]));
        assertTrue(Long.parseLong(f[9]) < 5000, "visto agora");
        assertTrue(Long.parseLong(f[11]) >= 3 * 3600_000L - 5000, "vida de 3 h atras");
    }

    @Test void chatNoticeKillsTheBossEverywhereInTheGroup() throws Exception {
        hp.report("Perto", aim(30, 900, 3100));
        hp.report("Longe", "D\t" + code + "\t6,99\t3100\t[2]Titi");
        String[] f = row(liveV2(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("30", "0", "1"), List.of(f[2], f[6], f[8]));
        // Cliente atrasado ainda vendo vivo: fica a morte.
        hp.report("Atrasado", seen(30, 3100));
        assertEquals("1", row(liveV2(adminNick)).orElseThrow().split("\t", -1)[8]);
        // Sem ninguem perto: morte sem posicao (serial -1), so para a DLL nova.
        String other = code;
        code = String.format("%05X", new Random().nextInt(0xFFFFF));
        hp.report("Longe", "D\t" + code + "\t53,13\t5000\t[64]Calliana Queen");
        f = row(liveV2(adminNick)).orElseThrow().split("\t", -1);
        assertEquals(List.of("-1", "53", "0", "5000", "1", "[64]Calliana Queen"), List.of(f[2], f[3], f[6], f[7], f[8], f[10]));
        assertTrue(row(live(adminNick)).isEmpty(), "DLL antiga nao recebe serial -1");
        assertTrue(other.length() > 0);
    }

    @Test void badLinesAreIgnored() throws Exception {
        assertEquals("I\t1500\n", hp.report("A", "R\tZZZ\t1\t6\t0\t0\t1\t2\t0\tx\n" + line(1, 4000, 3100, false) +
            "\nlixo\nD\t" + code + "\t6,x\t3100\tx\nD\t" + code + "\t6\t0\tx"));
        assertTrue(row(live(adminNick)).isEmpty());
    }
}
