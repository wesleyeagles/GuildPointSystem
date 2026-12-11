package com.guild.app.inventory;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.exception.AppException;
import com.guild.app.inventory.service.InventoryService;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class InventoryTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryService service;
    @Autowired MemberRepository members;
    @MockitoBean WebSocketPublisher ws;

    long member(String nick, String role) {
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true)", nick, role);
        return jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, nick);
    }
    static String nick(String p) { return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    void login(long id) {
        MemberPrincipal p = new MemberPrincipal(members.findById(id).orElseThrow());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }
    @AfterEach void logout() { SecurityContextHolder.clearContext(); }

    @Test void storesTheLatestCopyAndShowsItToAdmins() {
        String a = nick("A");
        long id = member(a, "MEMBRO");
        jdbc.update("""
            INSERT INTO game_lua_item(category,game_index,game_code,name,icon_id,sprite_sheet,sprite_cols,item_grade,level_required)
            VALUES('POTION',1,'ipxyz01','Pope HP Potion 4000',7,'/sprites/potions.png',16,0,0)""");
        assertEquals(2, service.ingest(a, "4\t18\t94\txyz01\tPope HP Potion 4000\n0\t19\t1\t\tUnknown Thing\n"));
        // Cópia nova substitui a anterior inteira.
        assertEquals(2, service.ingest(a, "4\t19\t99\txyz01\tPope HP Potion 4000\n1\t0\t43\t\tQuantum Scanner\n"));

        login(member(nick("M"), "MEMBRO"));
        assertThrows(AppException.class, () -> service.get(id));

        login(member(nick("L"), "ADMINISTRADOR"));
        var inv = service.get(id);
        assertEquals(a, inv.character());
        assertNotNull(inv.updatedAt());
        assertEquals(2, inv.items().size());
        var first = inv.items().get(0);
        assertEquals(1, first.bag());
        assertNull(first.gameIcon());
        var potion = inv.items().get(1);
        assertEquals(19, potion.slot());
        assertEquals(99, potion.quantity());
        assertNotNull(potion.gameIcon());
        assertEquals(7, potion.gameIcon().iconId());

        var none = service.get(member(nick("N"), "MEMBRO"));
        assertNull(none.updatedAt());
    }
}
