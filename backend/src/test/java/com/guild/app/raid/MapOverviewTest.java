package com.guild.app.raid;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.member.repository.MemberRepository;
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
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Janela de mapas da DLL (1.83.0): Líder/Administrador vê membros e inimigos de todos os mapas. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MapOverviewTest {
    @Autowired EnemyRadarService radar;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean WebSocketPublisher ws;
    final List<Long> created = new ArrayList<>();
    long adminId;
    String adminNick, scoutNick, memberNick;
    static final String VITALS = "50\t10\t800\t0\t300\t0\t40";

    long member(String nick, String role) {
        long id = jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true) RETURNING id",
            Long.class, nick, role);
        created.add(id);
        return id;
    }
    static String nick(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    MemberPrincipal as(long id) { return new MemberPrincipal(members.findById(id).orElseThrow()); }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM enemy_guild");
        adminNick = nick("Adm");
        adminId = member(adminNick, "ADMINISTRADOR");
        scoutNick = nick("Scout");
        member(scoutNick, "MEMBRO");
        memberNick = nick("Memb");
        member(memberNick, "MEMBRO");
    }
    @AfterEach void cleanup() {
        for (var g : radar.view(as(adminId)).guilds()) radar.remove(g.id(), as(adminId));
        jdbc.update("DELETE FROM enemy_guild");
        jdbc.update("DELETE FROM game_map_bounds WHERE map_code=987");
        for (long id : created) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id=? OR target_id=?", id, id);
            jdbc.update("DELETE FROM member WHERE id=?", id);
        }
    }

    void report(String character, String body) throws Exception {
        mvc.perform(post("/api/raids/game/status").param("character", character).param("fx", "8")
                .contentType(MediaType.TEXT_PLAIN).content(body))
            .andExpect(status().isOk());
    }

    @Test void leadersSeeMembersAndEnemiesOfEveryMap() throws Exception {
        radar.add(new EnemyRadarService.NewGuild("Betrayed"), as(adminId));
        jdbc.update("INSERT INTO game_map_bounds(map_code,min_x,min_z,max_x,max_z,updated_at) VALUES(987,-100,-200,300,400,now())");
        // O olheiro está no Elan (53) e vê um inimigo; o Admin está em outro mapa.
        report(scoutNick, VITALS + "\nL\t53\t100\t200\nX\tJudas\tBetrayed\t110\t-220");
        report(adminNick, VITALS + "\nL\t1\t0\t0");
        String body = mvc.perform(get("/api/raids/game/overview").param("character", adminNick))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(body.contains("M\t987\t-100\t-200\t300\t400\n"), body);
        assertTrue(body.contains("G\t" + scoutNick + "\t53,100,200\t"), body);
        assertTrue(body.contains("G\t" + adminNick + "\t1,0,0\t"), body);
        // Inimigo com o mapa de quem viu e quem viu no fim.
        assertTrue(body.contains("X\tJudas\tBetrayed\t53,110,-220\t0\t" + scoutNick + "\n"), body);
    }

    @Test void onlyLeadersAndAdminsGetTheOverview() throws Exception {
        mvc.perform(get("/api/raids/game/overview").param("character", memberNick)).andExpect(status().isForbidden());
        mvc.perform(get("/api/raids/game/overview").param("character", nick("Ninguem"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/raids/game/overview")).andExpect(status().isForbidden());
    }
}
