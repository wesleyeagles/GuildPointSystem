package com.guild.app.chatgroup;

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

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ChatGroupTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean WebSocketPublisher ws;
    final List<Long> created = new ArrayList<>();
    String owner, friend, outsider;

    long member(String nick, String status) {
        long id = jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'MEMBRO',?,true) RETURNING id",
            Long.class, nick, status);
        created.add(id);
        return id;
    }
    static String nick(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }

    String exchange(String character, long after, String body, int expected) throws Exception {
        return mvc.perform(post("/api/chat-groups/game").param("character", character).param("after", Long.toString(after))
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8)).content(body))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }
    static long cursor(String r) { return Long.parseLong(r.split("\n")[0]); }
    static long groupId(String r) {
        return r.lines().filter(l -> l.startsWith("G\t")).map(l -> Long.parseLong(l.split("\t")[1])).findFirst().orElseThrow();
    }

    @BeforeEach void setup() {
        owner = nick("Own");
        friend = nick("Fri");
        outsider = nick("Out");
        member(owner, "APROVADO");
        member(friend, "APROVADO");
    }

    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM chat_group WHERE owner_name IN (?, ?, ?)", owner.toLowerCase(), friend.toLowerCase(), outsider.toLowerCase());
        for (long id : created) jdbc.update("DELETE FROM member WHERE id=?", id);
    }

    @Test void createInviteAcceptAndTalk() throws Exception {
        String r = exchange(owner, 0, "C\tRaid Sexta\tRaid\t2\t" + friend + "," + outsider, 200);
        long g = groupId(r);
        long c = cursor(r);
        assertTrue(r.contains("G\t" + g + "\tRaid Sexta\tRaid\t2\tMEMBER\t" + owner.toLowerCase()), r);
        assertTrue(r.contains("U\t" + g + "\t" + owner + "\tMEMBER\t1\t1"), r);
        assertTrue(r.contains("U\t" + g + "\t" + outsider + "\tINVITED\t0\t0"), r);

        // Quem é de fora do site entra porque tem convite; vê o grupo como convite, sem mensagens.
        String o = exchange(outsider, 0, "", 200);
        assertTrue(o.contains("G\t" + g + "\tRaid Sexta\tRaid\t2\tINVITED\t"), o);
        assertFalse(o.contains("U\t"), o);
        long oc = cursor(o);
        exchange(owner, c, "M\t" + g + "\tbora BD", 200);
        assertFalse(exchange(outsider, oc, "", 200).contains("bora BD"));

        // Aceita e passa a receber.
        String a = exchange(outsider, oc, "A\t" + g, 200);
        assertTrue(a.contains("S\t" + g + "\t" + outsider + " entrou no grupo"), a);
        exchange(owner, c, "M\t" + g + "\tchego 21:50", 200);
        String got = exchange(outsider, cursor(a), "", 200);
        assertTrue(got.contains("M\t" + g + "\t" + owner + "\tchego 21:50"), got);

        // Membro aprovado sem convite não manda nada no grupo.
        String stranger = nick("Str");
        member(stranger, "APROVADO");
        exchange(stranger, 0, "M\t" + g + "\tspam", 200);
        assertFalse(exchange(owner, c, "", 200).contains("spam"));
    }

    @Test void outsiderWithoutGroupIsRefusedAndCannotCreate() throws Exception {
        exchange(outsider, 0, "C\tX\tX\t0\t", 403);
        String pending = nick("Pen");
        member(pending, "PENDENTE");
        exchange(pending, 0, "", 403);
    }

    @Test void ownerKicksAndLeavingPassesOwnership() throws Exception {
        long g = groupId(exchange(owner, 0, "C\tG\tG\t0\t" + friend + "," + outsider, 200));
        exchange(friend, 0, "A\t" + g, 200);
        exchange(friend, 0, "K\t" + g + "\t" + owner, 200);  // só o dono tira
        assertTrue(exchange(owner, 0, "", 200).contains("U\t" + g + "\t" + owner + "\t"));
        exchange(owner, 0, "K\t" + g + "\t" + outsider, 200);
        exchange(outsider, 0, "", 403);                      // saiu do único grupo e não é do site
        exchange(owner, 0, "L\t" + g, 200);
        assertEquals(friend.toLowerCase(), jdbc.queryForObject("SELECT owner_name FROM chat_group WHERE id=?", String.class, g));
        exchange(friend, 0, "L\t" + g, 200);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM chat_group WHERE id=?", Integer.class, g));
    }

    @Test void groupIsLimitedToEight() throws Exception {
        StringBuilder nicks = new StringBuilder();
        for (int i = 0; i < 9; i++) nicks.append(nick("N")).append(',');
        long g = groupId(exchange(owner, 0, "C\tG\tG\t0\t" + nicks, 200));
        assertEquals(8, jdbc.queryForObject("SELECT count(*) FROM chat_group_member WHERE group_id=?", Integer.class, g));
    }
}
