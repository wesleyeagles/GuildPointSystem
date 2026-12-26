package com.guild.app.worngear;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pecas vestidas: a DLL manda as do proprio personagem e um membro aprovado le as de outro. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class WornGearTest {
    static final String GEAR = "0 5 3817 4FFFFF55 102\n3 6 8162 7FFFFFFF 124\n11 9 40 FFFFFFFF 7";

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    String me, mate, pending;

    String member(String status) {
        String nick = "Wg" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'MEMBRO',?,true)", nick, status);
        return nick;
    }

    void send(String nick, String body, int expected) throws Exception {
        mvc.perform(post("/api/worn-gear/game").param("character", nick).contentType(MediaType.TEXT_PLAIN).content(body))
                .andExpect(status().is(expected));
    }

    void read(String character, String nick, int expected) throws Exception {
        mvc.perform(get("/api/worn-gear/game").param("character", character).param("nick", nick)).andExpect(status().is(expected));
    }

    @BeforeEach void setup() {
        me = member("APROVADO");
        mate = member("APROVADO");
        pending = member("PENDENTE");
    }

    @Test void memberReadsTheLastGearOfAnother() throws Exception {
        read(me, mate, 404);  // a DLL dele ainda nao mandou
        send(mate, "0 5 1 FFFFFFFF 1", 200);
        send(mate, GEAR + "\n", 200);
        mvc.perform(get("/api/worn-gear/game").param("character", me).param("nick", mate.toUpperCase()))
                .andExpect(status().isOk()).andExpect(content().string(GEAR));
        send(mate, "", 200);  // tirou tudo
        mvc.perform(get("/api/worn-gear/game").param("character", me).param("nick", mate))
                .andExpect(status().isOk()).andExpect(content().string(""));
    }

    @Test void refusesStrangersAndBrokenCopies() throws Exception {
        send(mate, GEAR, 200);
        send(pending, GEAR, 403);
        read(pending, mate, 403);
        read(me, pending, 404);
        read(me, "Desconhecido", 404);
        read(me, "a b", 400);
        for (String bad : new String[]{"12 5 1 F 1", "0 5 1 F 1\n0 5 1 F 1", "0 5 1 xyz 1", "0 5 1 F", "<b>"}) send(mate, bad, 400);
        mvc.perform(get("/api/worn-gear/game").param("character", me).param("nick", mate)).andExpect(content().string(GEAR));
    }
}
