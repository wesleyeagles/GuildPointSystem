package com.guild.app.raid;

import com.guild.app.ally.service.MapOverviewViewerService;
import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.exception.AppException;
import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** DLL dos aliados (allyinfo): envia sem conta, vê o Mapa Geral se o Admin liberou, e a vida dos PBs ao vivo. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AllyInfoTest {
    @Autowired EnemyRadarService radar;
    @Autowired MapOverviewViewerService viewers;
    @Autowired com.guild.app.ally.service.PbLiveService pbs;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean WebSocketPublisher ws;
    final List<Long> created = new ArrayList<>();
    long adminId, memberId;
    String adminNick, memberNick, allyNick, boss;
    static final String VITALS = "50\t10\t800\t0\t300\t0\t40";

    long member(String nick, String role) {
        long id = jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true) RETURNING id",
            Long.class, nick, role);
        created.add(id);
        return id;
    }
    static String nick(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    MemberPrincipal as(long id) { return new MemberPrincipal(members.findById(id).orElseThrow()); }
    void login(long id) {
        var p = as(id);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM enemy_guild");
        jdbc.update("DELETE FROM map_overview_viewer");
        adminNick = nick("Adm");
        adminId = member(adminNick, "ADMINISTRADOR");
        memberNick = nick("Memb");
        memberId = member(memberNick, "MEMBRO");
        allyNick = nick("Ener");
        boss = nick("Boss");
        jdbc.update("INSERT INTO pb_boss(name, kind) VALUES(?, 'ROTACAO')", boss);
        pbs.namesChanged();
    }
    @AfterEach void cleanup() {
        SecurityContextHolder.clearContext();
        for (var g : radar.view(as(adminId)).guilds()) radar.remove(g.id(), as(adminId));
        jdbc.update("DELETE FROM enemy_guild");
        jdbc.update("DELETE FROM map_overview_viewer");
        jdbc.update("DELETE FROM pb_presence WHERE kill_id IN (SELECT id FROM pb_kill WHERE boss_name=?)", boss);
        jdbc.update("DELETE FROM pb_kill WHERE boss_name=?", boss);
        jdbc.update("DELETE FROM pb_boss WHERE name=?", boss);
        for (long id : created) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id=? OR target_id=?", id, id);
            jdbc.update("DELETE FROM member WHERE id=?", id);
        }
    }

    String ally(String character, String body) throws Exception {
        return mvc.perform(post("/api/ally/game/status").param("character", character)
                .contentType(MediaType.TEXT_PLAIN).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
    String overview(String character, int v) throws Exception {
        return mvc.perform(get("/api/raids/game/overview").param("character", character).param("v", String.valueOf(v)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test void allySharesPositionEnemiesAndBossHpAndGetsTheListsBack() throws Exception {
        radar.add(new EnemyRadarService.NewGuild("Betrayed"), as(adminId));
        String reply = ally(allyNick, "N\tEnergy\nL\t25\t100\t200\nX\tJudas\tBetrayed\t110\t-220\nH\t77\t150\t250\t42\t" + boss
            + "\nZ\tlinha\tnova\n");
        assertTrue(reply.startsWith("V\t0\n"), reply);
        // Nosso Admin com a allyinfo: abre o Mapa Geral sem estar na lista.
        assertTrue(ally(adminNick, "L\t1\t0\t0").startsWith("V\t1\n"));
        assertTrue(ally(memberNick, "L\t1\t0\t0").startsWith("V\t0\n"));
        assertTrue(reply.contains("W\tBetrayed\n"), reply);
        assertTrue(reply.contains("K\t" + boss + "\n"), reply);

        String v2 = overview(adminNick, 2);
        assertTrue(v2.contains("A\t" + allyNick + "\tEnergy\t25,100,200\t"), v2);
        assertTrue(v2.contains("X\tJudas\tBetrayed\t25,110,-220\t0\t" + allyNick + " (Energy)\n"), v2);
        assertTrue(v2.contains("P\t" + boss + "\t25,150,250\t42\t0\t0\n"), v2);
        // A 1.83.0 (sem v) recusaria linhas novas: não recebe aliados nem PBs.
        String v1 = overview(adminNick, 1);
        assertFalse(v1.contains("A\t" + allyNick), v1);
        assertFalse(v1.contains("P\t" + boss), v1);

        // Os inimigos vistos pelo aliado também chegam nos pontos vermelhos de quem vê o Mapa Geral (aqui o Admin);
        // o membro comum não recebe os pontos.
        String status = mvc.perform(post("/api/raids/game/status").param("character", adminNick).param("fx", "8")
                .contentType(MediaType.TEXT_PLAIN).content(VITALS + "\nL\t25\t0\t0"))
            .andReturn().getResponse().getContentAsString();
        assertTrue(status.contains("X\tJudas\tBetrayed\t25,110,-220\t"), status);
        String plain = mvc.perform(post("/api/raids/game/status").param("character", memberNick).param("fx", "8")
                .contentType(MediaType.TEXT_PLAIN).content(VITALS + "\nL\t25\t0\t0"))
            .andReturn().getResponse().getContentAsString();
        assertFalse(plain.contains("X\tJudas"), plain);

        // Morte do boss: fica como morto.
        ally(allyNick, "L\t25\t100\t200\nD\t77\t" + boss);
        assertTrue(overview(adminNick, 2).contains("P\t" + boss + "\t25,150,250\t0\t0\t1\n"));
    }

    @Test void ourDllFeedsLiveBossHpThroughPbHistory() throws Exception {
        mvc.perform(post("/api/pb-history/game").param("character", memberNick).param("map", "13")
                .contentType(MediaType.TEXT_PLAIN).content("H\t9\t10\t20\t81\t" + boss + "\n"))
            .andExpect(status().isOk());
        assertTrue(overview(adminNick, 2).contains("P\t" + boss + "\t13,10,20\t81\t0\t0\n"));
        // "H" é só ao vivo: não abre registro no histórico.
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pb_kill WHERE boss_name=?", Integer.class, boss));
    }

    @Test void adminChoosesWhoElseSeesTheOverview() throws Exception {
        mvc.perform(get("/api/raids/game/overview").param("character", allyNick)).andExpect(status().isForbidden());
        mvc.perform(get("/api/raids/game/overview").param("character", memberNick)).andExpect(status().isForbidden());

        login(memberId);
        assertThrows(AppException.class, () -> viewers.add(new MapOverviewViewerService.NewViewer(allyNick, null)));
        login(adminId);
        assertThrows(AppException.class, () -> viewers.add(new MapOverviewViewerService.NewViewer("com espaco", null)));
        viewers.add(new MapOverviewViewerService.NewViewer(allyNick, "Líder da Energy"));
        var list = viewers.add(new MapOverviewViewerService.NewViewer(memberNick, null));
        assertEquals(2, list.size());
        assertThrows(AppException.class, () -> viewers.add(new MapOverviewViewerService.NewViewer(allyNick.toUpperCase(), null)));

        overview(allyNick.toLowerCase(), 2);
        overview(memberNick, 1);
        assertTrue(ally(allyNick, "L\t1\t0\t0").startsWith("V\t1\n"));

        login(adminId);
        long id = viewers.list().stream().filter(v -> v.name().equals(allyNick)).findFirst().orElseThrow().id();
        viewers.remove(id);
        mvc.perform(get("/api/raids/game/overview").param("character", allyNick)).andExpect(status().isForbidden());
    }

    @Test void badAllyRequestsAreRefusedOrIgnored() throws Exception {
        mvc.perform(post("/api/ally/game/status").contentType(MediaType.TEXT_PLAIN).content("L\t1\t0\t0"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ally/game/status").param("character", "com espaco").contentType(MediaType.TEXT_PLAIN).content(""))
            .andExpect(status().isBadRequest());
        // Linhas quebradas não derrubam o envio; sem posição, o aliado não aparece.
        ally(allyNick, "L\tx\t0\t0\nH\tx\nX\t\n");
        assertFalse(overview(adminNick, 2).contains("A\t" + allyNick));
    }
}
