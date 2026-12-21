package com.guild.app.marquee;

import com.guild.app.translate.service.ChatTranslator;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class MarqueeTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MarqueeService service;
    @MockitoBean WebSocketPublisher ws;
    @MockitoBean ChatTranslator translator;
    String leader, admin, member, pending;

    String member(String prefix, String role, String status) {
        String nick = prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,?,true)", nick, role, status);
        return nick;
    }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM game_marquee");
        // A cópia em memória sobrevive entre os testes (o banco volta no rollback): começa de novo.
        service.forget();
        jdbc.update("UPDATE member SET role='ADMINISTRADOR' WHERE role='LIDER'");  // só pode haver um Líder
        leader = member("Ldr", "LIDER", "APROVADO");
        admin = member("Adm", "ADMINISTRADOR", "APROVADO");
        member = member("Mem", "MEMBRO", "APROVADO");
        pending = member("Pen", "MEMBRO", "PENDENTE");
    }

    ResultActions put(String character, String body) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.put("/api/marquee/game").param("character", character)
            .contentType("text/plain;charset=UTF-8").content(body.getBytes(StandardCharsets.UTF_8)));
    }

    String game(String character) throws Exception {
        return mvc.perform(get("/api/marquee/game").param("character", character)).andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    }

    static final String BODY = "1\tTOP\t36\t20\t120\t101010\t70\tFFD54F\tBD às 21h, todos no Discord!";

    @Test void leaderSavesAndEveryMemberSeesIt() throws Exception {
        put(leader, BODY).andExpect(status().isNoContent());
        String line = game(member);
        String[] f = line.replace("\n", "").split("\t");
        assertEquals(11, f.length);
        assertEquals("1", f[1]);
        assertEquals("TOP", f[2]);
        assertEquals("36", f[3]);
        assertEquals("20", f[4]);
        assertEquals("120", f[5]);
        assertEquals("101010", f[6]);
        assertEquals("70", f[7]);
        assertEquals("FFD54F", f[8]);
        assertEquals(leader, f[9]);
        assertEquals("BD às 21h, todos no Discord!", f[10]);
        assertEquals(Long.parseLong(f[0]), service.version());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE type='MARQUEE_UPDATED'", Integer.class));
    }

    @Test void onlyLeaderOrAdminChangesIt() throws Exception {
        put(member, BODY).andExpect(status().isForbidden());
        put(pending, BODY).andExpect(status().isForbidden());
        put(admin, BODY).andExpect(status().isNoContent());
        mvc.perform(delete("/api/marquee/game").param("character", member)).andExpect(status().isForbidden());
    }

    @Test void notMembersSeeNothing() throws Exception {
        put(leader, BODY).andExpect(status().isNoContent());
        mvc.perform(get("/api/marquee/game").param("character", pending)).andExpect(status().isNoContent());
        mvc.perform(get("/api/marquee/game").param("character", "NinguemAqui")).andExpect(status().isNoContent());
    }

    @Test void stopKeepsItAndRemoveDeletesIt() throws Exception {
        put(leader, BODY).andExpect(status().isNoContent());
        long playing = service.version();
        put(leader, BODY.replaceFirst("1", "0")).andExpect(status().isNoContent());
        assertTrue(service.version() > playing);
        assertEquals("0", game(member).split("\t")[1]);
        mvc.perform(delete("/api/marquee/game").param("character", leader)).andExpect(status().isNoContent());
        assertEquals(0, service.version());
        mvc.perform(get("/api/marquee/game").param("character", member)).andExpect(status().isNoContent());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM game_marquee", Integer.class));
    }

    @Test void rejectsInvalidValues() throws Exception {
        put(leader, "1\tLEFT\t36\t20\t120\t101010\t70\tFFD54F\tOi").andExpect(status().isBadRequest());
        put(leader, "1\tTOP\t5\t20\t120\t101010\t70\tFFD54F\tOi").andExpect(status().isBadRequest());
        put(leader, "1\tTOP\t36\t20\t120\tZZZZZZ\t70\tFFD54F\tOi").andExpect(status().isBadRequest());
        put(leader, "1\tTOP\t36\t20\t120\t101010\t70\tFFD54F\t   ").andExpect(status().isBadRequest());
        put(leader, "1\tTOP\t36\t20\t120\t101010\t70\tFFD54F\t" + "a".repeat(151)).andExpect(status().isBadRequest());
        put(leader, "Oi").andExpect(status().isBadRequest());
        assertEquals(0, service.version());
    }

    @Test void shoutCarriesTheVersion() throws Exception {
        mvc.perform(get("/api/shout/game").param("character", member))
            .andExpect(header().string(MarqueeService.VERSION_HEADER, "0"));
        put(leader, BODY).andExpect(status().isNoContent());
        mvc.perform(get("/api/shout/game").param("character", member))
            .andExpect(header().string(MarqueeService.VERSION_HEADER, Long.toString(service.version())));
    }
}
