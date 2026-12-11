package com.guild.app.rift;

import com.guild.app.common.exception.AppException;
import com.guild.app.rift.service.RiftService;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RiftTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RiftService service;
    @MockitoBean WebSocketPublisher ws;

    static final long NOW = 1_800_000_000L;

    String member() {
        String nick = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,'MEMBRO','APROVADO',true)", nick);
        return nick;
    }
    void at(long epoch) { service.useClock(Clock.fixed(Instant.ofEpochSecond(epoch), ZoneOffset.UTC)); }
    @AfterEach void reset() { service.useClock(Clock.systemUTC()); }

    @Test void sharesTheNoticeWithMembersWhoCameLater() {
        jdbc.update("DELETE FROM rift_notice");
        String a = member(), b = member();
        at(NOW);
        String list = service.game(a, "F\t" + (NOW + 600) + "\t38\t40\tEther\tMystic Rift (Caliana)\n");
        assertEquals((NOW + 600) + "\t" + (NOW + 600 + RiftService.OPEN_SECONDS) + "\t38\t40\tEther\tMystic Rift (Caliana)\n", list);
        // Outro membro viu o mesmo aviso (relogio 20 s diferente): fica um so.
        at(NOW + 5);
        assertEquals(list, service.game(b, "F\t" + (NOW + 620) + "\t38\t40\tether\tMystic Rift (Caliana)\n"));
        // Quem entrou depois so pede a lista.
        at(NOW + 1200);
        assertEquals(list, service.game(b, ""));
        // Outro rift entra junto.
        String both = service.game(a, "F\t" + (NOW + 1800) + "\t90\t65\tCauldron Vulcano\tFade Rift (BaBa)\n");
        assertEquals(2, both.split("\n").length);
        // Aviso de fim apaga so aquele.
        String left = service.game(b, "E\tMystic Rift (Caliana)\n");
        assertTrue(left.contains("Fade Rift (BaBa)") && !left.contains("Caliana"));
        // Expira 1 h depois de formar.
        at(NOW + 1800 + RiftService.OPEN_SECONDS);
        assertEquals("", service.game(a, null));
    }

    @Test void ignoresBadLinesAndUnknownCharacters() {
        at(NOW);
        String a = member();
        assertThrows(AppException.class, () -> service.game("ninguem-" + UUID.randomUUID(), ""));
        String before = service.game(a, "");
        assertEquals(before, service.game(a, String.join("\n",
            "F\tx\t38\t40\tEther\tMystic Rift (A)",
            "F\t" + (NOW + 600) + "\t1\t40\tEther\tMystic Rift (B)",
            "F\t" + (NOW + 600) + "\t38\t40\tEther\tShip (C)",
            "F\t" + (NOW + 99_999) + "\t38\t40\tEther\tMystic Rift (D)",
            "lixo")));
    }
}
