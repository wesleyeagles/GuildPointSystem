package com.guild.app.partyclass;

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

/** Classe dos integrantes da PT: a lida do jogo vence a do perfil; quem nao e do site fica de fora. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PartyClassTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    String me, mate, pending;

    String member(String status, String clazz) {
        String nick = "Pc" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete,class_id) VALUES(?,'MEMBRO',?,true,"
                + "(SELECT id FROM character_class WHERE name=?))", nick, status, clazz);
        return nick;
    }

    void ingest(String nick, String extra, int expected) throws Exception {
        mvc.perform(post("/api/character-status/ingest").contentType(MediaType.APPLICATION_JSON).content(
                "{\"gid\":" + (Math.abs(nick.hashCode()) + 1L) + ",\"character\":\"" + nick + "\",\"level\":50,\"expPercent\":1.0,"
                        + "\"hp\":1,\"hpMax\":1,\"fp\":0,\"fpMax\":0,\"sp\":0,\"spMax\":0" + extra + "}"))
                .andExpect(status().is(expected));
    }

    void expect(String nicks, String body) throws Exception {
        mvc.perform(get("/api/party-class/game").param("character", me).param("nicks", nicks))
                .andExpect(status().isOk()).andExpect(content().string(body));
    }

    @BeforeEach void setup() {
        me = member("APROVADO", "Assassin");
        mate = member("APROVADO", "Grazier");
        pending = member("PENDENTE", "Warlock");
    }

    @Test void profileClassUntilTheDllReportsTheRealOne() throws Exception {
        expect(mate + ",Desconhecido," + pending + "," + me, mate + "\tGrazier\n" + me + "\tAssassin\n");
        ingest(mate, ",\"gameClass\":\"DARKPRIEST\"", 204);
        expect(mate.toUpperCase(), mate.toUpperCase() + "\tDARKPRIEST\n");
        ingest(mate, "", 204);  // DLL antiga em outro PC nao apaga
        expect(mate, mate + "\tDARKPRIEST\n");
    }

    @Test void refusesInvalidClassAndStrangers() throws Exception {
        ingest(mate, ",\"gameClass\":\"A\\tB\"", 400);
        mvc.perform(get("/api/party-class/game").param("character", pending).param("nicks", mate)).andExpect(status().isForbidden());
        mvc.perform(get("/api/party-class/game").param("nicks", mate)).andExpect(status().isBadRequest());
        expect("", "");
    }
}
