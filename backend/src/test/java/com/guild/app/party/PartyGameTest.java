package com.guild.app.party;

import com.guild.app.party.service.PartyGameService;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Janela PARTY da DLL 2.10.0: sem login, pelo personagem; membro comum não mexe na PT dos outros; Admin mexe em todas, como no site. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PartyGameTest {
    @Autowired PartyGameService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired jakarta.persistence.EntityManager em;
    @MockitoBean WebSocketPublisher ws;
    String leader, mia, tofu, admin, pending;
    long leaderId, miaId, tofuId, adminId;

    record Answer(int status, String body) {
        List<String> lines(String type) { return body.lines().filter(l -> l.startsWith(type + "\t")).toList(); }
        String[] only(String type) { var l = lines(type); assertEquals(1, l.size(), body); return l.getFirst().split("\t", -1); }
    }

    static String nick(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    long member(String nick, String role, String status) {
        return jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,?,true) RETURNING id", Long.class, nick, role, status);
    }
    Answer send(MockHttpServletRequestBuilder request) throws Exception {
        em.flush(); em.clear();
        var r = mvc.perform(request).andReturn().getResponse();
        em.flush(); em.clear();
        return new Answer(r.getStatus(), new String(r.getContentAsByteArray(), StandardCharsets.UTF_8));
    }
    Answer act(String who, String action, Object... params) throws Exception {
        var request = post("/api/party-game/" + action).param("character", who);
        for (int i = 0; i < params.length; i += 2) request.param(params[i].toString(), params[i + 1].toString());
        return send(request);
    }
    Answer board(String who) throws Exception { return send(get("/api/party-game").param("character", who)); }
    Answer cards(String who) throws Exception { return send(get("/api/party-game/cards").param("character", who)); }
    long partyOf(long member) { return jdbc.queryForObject("SELECT party_id FROM party_member WHERE member_id=?", Long.class, member); }
    int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM party_pending"); jdbc.update("DELETE FROM party_member");
        jdbc.update("DELETE FROM party_lfg"); jdbc.update("DELETE FROM party");
        ReflectionTestUtils.setField(AopTestUtils.<Object>getTargetObject(service), "cached", null);
        leader = nick("Lead"); mia = nick("Mia"); tofu = nick("Tofu"); admin = nick("Adm"); pending = nick("Pen");
        leaderId = member(leader, "MEMBRO", "APROVADO");
        miaId = member(mia, "MEMBRO", "APROVADO");
        tofuId = member(tofu, "MEMBRO", "APROVADO");
        adminId = member(admin, "ADMINISTRADOR", "APROVADO");
        member(pending, "MEMBRO", "PENDENTE");
    }

    @Test void createAskAndAccept() throws Exception {
        var created = send(post("/api/party-game/create").param("character", leader).param("kind", "BD").param("map", "ETHER")
            .contentType("text/plain;charset=UTF-8").content("White\tHole ção"));
        assertEquals(200, created.status(), created.body());
        String[] party = created.only("T");
        assertEquals(List.of("BD", "ETHER", "White Hole ção", "0"), List.of(party[2], party[4], party[5], party[6]));
        String[] row = created.only("M");
        assertEquals(leader, row[2]);
        assertEquals("1", row[7]);
        assertEquals(String.valueOf(leaderId), created.only("P")[1]);

        assertEquals(204, cards(leader).status());
        assertEquals("1", act(mia, "join", "id", party[1]).only("T")[6]);
        assertEquals(409, act(mia, "join", "id", party[1]).status());
        String[] card = cards(leader).only("C");
        assertEquals(List.of("REQUEST", mia, "ETHER"), List.of(card[2], card[7], card[5]));
        assertEquals(204, cards(mia).status());
        assertEquals(2, act(leader, "accept", "id", card[1]).lines("M").size());
        assertEquals(partyOf(leaderId), partyOf(miaId));
        assertEquals(204, cards(leader).status());
        assertEquals(404, act(leader, "accept", "id", card[1]).status());
    }

    @Test void queuePullKickAndLeave() throws Exception {
        act(leader, "create", "kind", "BD", "map", "SEM_MAPA");
        assertEquals("BD", act(mia, "queue", "kind", "BD").only("Q")[2]);
        assertEquals(400, act(mia, "kick", "id", tofuId).status());
        var pulled = act(leader, "pull", "id", miaId);
        assertEquals(200, pulled.status(), pulled.body());
        assertEquals(0, pulled.lines("Q").size());
        var refused = act(mia, "kick", "id", leaderId);
        assertEquals(403, refused.status(), refused.body() + jdbc.queryForList("SELECT * FROM party_member"));
        assertEquals(403, act(mia, "disband").status());
        assertEquals("1", act(mia, "afk", "id", 1).lines("M").getLast().split("\t", -1)[6]);
        assertEquals("0", act(mia, "afk", "id", 0).lines("M").getLast().split("\t", -1)[6]);
        assertEquals(200, act(leader, "leader", "id", miaId).status());
        assertEquals(403, act(leader, "kick", "id", miaId).status());
        assertEquals(1, act(mia, "kick", "id", leaderId).lines("M").size());
        assertEquals(0, act(mia, "leave").lines("T").size());
        assertEquals(200, act(mia, "unqueue").status());
        assertEquals(0, count("SELECT count(*) FROM party_lfg WHERE member_id=?", miaId));
    }

    @Test void disbandSendsEveryoneToTheQueue() throws Exception {
        act(leader, "create", "kind", "BD", "map", "MB");
        act(mia, "queue", "kind", "BD");
        act(leader, "pull", "id", miaId);
        var after = act(leader, "disband");
        assertEquals(0, after.lines("T").size());
        assertEquals(2, after.lines("Q").size());
    }

    @Test void invitesReachTheGuest() throws Exception {
        act(leader, "create", "kind", "BD", "map", "OC");
        long party = partyOf(leaderId);
        long id = jdbc.queryForObject("INSERT INTO party_pending(party_id,kind,initiator_id,target_id,status) VALUES(?,'INVITE',?,?,'PENDING') RETURNING id",
            Long.class, party, leaderId, miaId);
        assertEquals("INVITE", cards(mia).only("C")[2]);
        assertEquals(204, cards(leader).status());
        assertEquals(404, act(tofu, "accept", "id", id).status());
        assertEquals(200, act(mia, "reject", "id", id).status());
        assertEquals(204, cards(mia).status());
    }

    /** Líder/Administrador da guild faz pelo jogo o que faz no site, em qualquer PT (2.11.0); um membro comum, nada. */
    @Test void staffManagesEveryPartyLikeOnTheSite() throws Exception {
        act(leader, "create", "kind", "BD", "map", "ELAN");
        String party = String.valueOf(partyOf(leaderId));
        act(mia, "join", "id", party);
        String card = cards(leader).only("C")[1];
        assertEquals(204, cards(admin).status(), "o pedido dos outros não vira cartão na tela");
        assertEquals(List.of(card, party, mia), List.of(board(admin).only("R")).subList(1, 4));
        assertEquals(0, board(leader).lines("R").size());
        assertEquals(404, act(tofu, "accept", "id", card).status());
        for (String action : List.of("disband", "call", "discord")) assertEquals(403, act(tofu, action, "id", party).status(), action);
        for (String action : List.of("kick", "leader")) assertEquals(403, act(tofu, action, "id", leaderId).status(), action);
        for (String action : List.of("move", "dequeue")) assertEquals(403, act(tofu, action, "id", party, "target", leaderId).status(), action);
        assertEquals(1, count("SELECT count(*) FROM party_member"));

        assertEquals(2, act(admin, "accept", "id", card).lines("M").size());
        assertEquals(200, act(admin, "call", "id", party).status());
        assertEquals(200, act(admin, "leader", "id", miaId).status());
        assertEquals(400, act(admin, "kick", "id", miaId).status(), "o líder sai só depois de passar a liderança");
        assertEquals(1, act(admin, "kick", "id", leaderId).lines("M").size());
        assertEquals(400, act(admin, "kick", "id", tofuId).status());

        act(tofu, "create", "kind", "BD", "map", "ELAN");
        Answer moved = act(admin, "move", "id", partyOf(tofuId), "target", miaId);
        assertEquals(200, moved.status(), moved.body());
        assertEquals(partyOf(tofuId), partyOf(miaId));
        assertEquals(1, moved.lines("T").size());
        assertEquals(0, act(admin, "disband", "id", partyOf(tofuId)).lines("T").size());
        assertEquals(404, act(admin, "disband", "id", 999999999).status());
    }

    @Test void staffPutsMembersInTheQueueByNick() throws Exception {
        assertEquals(403, send(post("/api/party-game/enqueue").param("character", mia).param("kind", "BD").contentType("text/plain;charset=UTF-8").content(tofu)).status());
        assertEquals(200, enqueue(tofu.toUpperCase()).status());
        assertEquals(400, enqueue(tofu).status());
        assertEquals(200, enqueue(mia.substring(0, mia.length() - 2)).status());
        assertEquals(404, enqueue("NinguemComEsteNick").status());
        assertEquals(404, enqueue(pending).status(), "conta pendente não entra");
        assertEquals(400, enqueue(" ").status());
        member("Dup" + leader + "A", "MEMBRO", "APROVADO"); member("Dup" + leader + "B", "MEMBRO", "APROVADO");
        assertEquals(409, enqueue("Dup" + leader).status());
        assertEquals(1, act(admin, "dequeue", "id", tofuId).lines("Q").size());
    }
    Answer enqueue(String nick) throws Exception {
        return send(post("/api/party-game/enqueue").param("character", admin).param("kind", "BD").contentType("text/plain;charset=UTF-8").content(nick));
    }

    @Test void callReachesTheLeadersDll() throws Exception {
        act(leader, "create", "kind", "BD", "map", "MB");
        assertEquals(400, act(leader, "call").status());
        act(mia, "queue", "kind", "BD");
        act(leader, "pull", "id", miaId);
        assertEquals(200, act(leader, "call").status());
        assertTrue(send(get("/api/party-invites/pending").param("character", leader)).body().contains(mia));
    }

    @Test void refusesUnknownCharactersAndBadInput() throws Exception {
        assertEquals(403, board(pending).status());
        assertEquals(403, board("Ninguem" + tofuId).status());
        assertEquals(403, act(pending, "queue", "kind", "BD").status());
        assertEquals(400, act(mia, "queue", "kind", "X").status());
        assertEquals(400, act(mia, "create", "kind", "BD", "map", "LUA").status());
        assertEquals(400, act(mia, "join").status());
        assertEquals(404, act(mia, "explode").status());
        assertEquals(400, act(mia, "leave").status());
    }

    @Test void sharedNickUsesTheAccountThatIsPlaying() throws Exception {
        long twin = member(mia, "MEMBRO", "APROVADO");
        jdbc.update("INSERT INTO party_lfg(member_id,kind,queue_order) VALUES(?,'BD',1)", twin);
        assertEquals(String.valueOf(twin), board(mia).only("P")[1]);
    }

    @Test void onlyStaffHandlesEmptyParty() throws Exception {
        assertEquals("0", board(mia).only("P")[4]);
        assertEquals("1", board(admin).only("P")[4]);
        assertEquals(403, act(mia, "create-empty", "kind", "BD", "map", "OC").status());
        assertEquals(0, count("SELECT count(*) FROM party"));

        Answer made = act(admin, "create-empty", "kind", "BD", "map", "OC");
        assertEquals(200, made.status(), made.body());
        assertTrue(made.lines("M").isEmpty());
        String id = made.only("T")[1];
        assertEquals(200, act(mia, "queue", "kind", "BD").status());
        assertEquals(200, act(tofu, "queue", "kind", "BD").status());
        assertEquals(403, act(mia, "fill", "id", id, "target", miaId).status());
        assertEquals(403, act(mia, "drop-empty", "id", id).status());

        Answer filled = act(admin, "fill", "id", id, "target", miaId);
        assertEquals(200, filled.status(), filled.body());
        assertEquals(String.valueOf(miaId), filled.only("M")[1]);
        assertEquals("1", filled.only("M")[7]);
        // Com gente dentro, continua pondo gente da fila (2.10.2).
        assertEquals(403, act(leader, "fill", "id", id, "target", tofuId).status());
        assertEquals(400, act(admin, "fill", "id", id, "target", leaderId).status(), "fora da fila");
        assertEquals(200, act(admin, "fill", "id", id, "target", tofuId).status());
        assertEquals(409, act(admin, "drop-empty", "id", id).status());
        assertEquals(2, count("SELECT count(*) FROM party_member"));

        // Quem já está em uma PT também pode criar e apagar uma vazia.
        assertEquals(200, act(admin, "create", "kind", "EXP", "map", "ETHER").status());
        assertEquals(200, act(admin, "create-empty", "kind", "EXP", "map", "ELAN").status());
        long empty = jdbc.queryForObject("SELECT id FROM party WHERE leader_id IS NULL", Long.class);
        assertEquals(200, act(admin, "drop-empty", "id", empty).status());
        assertEquals(2, count("SELECT count(*) FROM party"));
    }
}
