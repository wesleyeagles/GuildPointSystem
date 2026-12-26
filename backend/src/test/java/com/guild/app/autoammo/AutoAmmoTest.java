package com.guild.app.autoammo;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.AuditLogType;
import com.guild.app.log.dto.LogFilter;
import com.guild.app.log.service.LogService;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AutoAmmoTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired jakarta.persistence.EntityManager em;
    @Autowired LogService logs;
    @Autowired MemberRepository members;
    @MockitoBean WebSocketPublisher ws;
    String leader, admin, a;
    long leaderId, adminId, aId;

    long member(String nick, String role) {
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true)", nick, role);
        return jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, nick);
    }
    static String nick(String p) { return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM auto_ammo_user");
        jdbc.update("UPDATE member SET role='ADMINISTRADOR' WHERE role='LIDER'");  // só pode haver um Líder
        leaderId = member(leader = nick("Ldr"), "LIDER");
        adminId = member(admin = nick("Adm"), "ADMINISTRADOR");
        aId = member(a = nick("Aaa"), "MEMBRO");
    }

    String header(String character) throws Exception {
        return mvc.perform(get("/api/shout/game/sender").param("character", character)).andReturn().getResponse().getHeader("X-Cerberus-Ammo");
    }
    MockHttpServletResponse list(String character) throws Exception {
        return mvc.perform(get("/api/auto-ammo/game/members").param("character", character)).andReturn().getResponse();
    }
    int set(String character, long id, boolean allowed) throws Exception {
        return mvc.perform(post("/api/auto-ammo/game/members/" + id).param("character", character).param("allowed", "" + allowed))
            .andReturn().getResponse().getStatus();
    }

    @Test void onlyTheLeaderHasItUntilReleased() throws Exception {
        assertEquals("2", header(leader.toLowerCase()));
        assertNull(header(admin));
        assertNull(header(a));
        assertNull(header("ninguem"));
        assertEquals(204, set(leader, aId, true));
        assertEquals("1", header(a));
        assertNull(header(admin));
        jdbc.update("UPDATE member SET suspended_at=now() WHERE id=?", aId);
        em.clear();  // o membro ja estava no cache do JPA desta transacao
        assertNull(header(a));
    }

    @Test void releasesAndRemoves() throws Exception {
        assertEquals(204, set(leader, aId, true));
        assertEquals(204, set(leader, aId, true));
        String lines = list(leader).getContentAsString(StandardCharsets.UTF_8);
        assertTrue(lines.contains(aId + "\t1\t" + a + "\n"), lines);
        assertTrue(lines.contains(adminId + "\t0\t" + admin + "\n"), lines);
        assertFalse(lines.contains(leader), lines);
        assertEquals(204, set(leader, aId, false));
        assertNull(header(a));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE type='AUTO_AMMO_ACCESS_UPDATED' AND target_id=?", Integer.class, aId));
        assertEquals(410, set(leader, 999_999_999L, true));
    }

    @Test void nobodyElseCanTellItExists() throws Exception {
        for (String who : new String[] {admin, a, "ninguem"}) {
            assertEquals(404, list(who).getStatus());
            assertEquals(404, set(who, aId, true));
        }
        assertEquals(204, set(leader, aId, true));
        assertEquals(404, list(a).getStatus());
        Mockito.verify(ws, Mockito.never()).publishLog(Mockito.any());
        // Nem o Líder vê na aba Logs, mesmo filtrando pelo tipo.
        var me = new MemberPrincipal(members.findById(leaderId).orElseThrow());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(me, null, me.getAuthorities()));
        try {
            var page = logs.list(new LogFilter(AuditLogType.AUTO_AMMO_ACCESS_UPDATED, null, null), PageRequest.of(0, 10));
            assertEquals(0, page.getTotalElements());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
