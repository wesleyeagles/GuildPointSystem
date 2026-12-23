package com.guild.app.gamead;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.shout.service.GameLanguage;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GameAdTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired GameAdService service;
    @Autowired GameLanguage language;
    @Autowired MemberRepository members;
    @MockitoBean WebSocketPublisher ws;
    long adminId, memberId;
    String memberNick, englishNick, pendingNick;

    static final Instant NOW = Instant.parse("2026-12-22T15:00:00Z");
    /** Começo de um MP4 de verdade ("ftyp" no byte 4) e um pouco de conteúdo. */
    static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '1'};

    static final GameAdService.PlayRequest ALL = new GameAdService.PlayRequest(true, null);

    static String nick(String p) { return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }

    long member(String nick, String role, String status) {
        jdbc.update("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,?,true)", nick, role, status);
        return jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, nick);
    }

    MemberPrincipal as(long id) { return new MemberPrincipal(members.findById(id).orElseThrow()); }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM game_ad_play");
        jdbc.update("DELETE FROM game_ad_play_character");
        jdbc.update("DELETE FROM game_ad");
        service.forget();
        service.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        adminId = member(nick("Adm"), "ADMINISTRADOR", "APROVADO");
        memberNick = nick("Mem");
        memberId = member(memberNick, "MEMBRO", "APROVADO");
        englishNick = nick("Eng");
        member(englishNick, "MEMBRO", "APROVADO");
        jdbc.update("UPDATE member SET english_player=true WHERE nickname=?", englishNick);
        pendingNick = nick("Pen");
        member(pendingNick, "MEMBRO", "PENDENTE");
        language.forget();
    }

    @AfterEach void reset() {
        service.useClock(Clock.systemUTC());
        service.forget();
    }

    String game(String character) throws Exception {
        return mvc.perform(get("/api/ads/game").param("character", character))
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    long upload() {
        return service.upload(as(adminId), "Magalu.mp4", MP4).ads().get(0).id();
    }

    @Test void adminUploadsAndPlaysForMembers() throws Exception {
        long id = upload();
        assertEquals("Magalu", service.view(as(adminId)).ads().get(0).name());
        assertEquals(0, service.version());
        assertEquals("", game(memberNick));

        service.play(as(adminId), id, ALL);
        assertTrue(service.version() > 0);
        String[] f = game(memberNick).replace("\n", "").split("\t");
        assertEquals(4, f.length);
        assertEquals(Long.toString(service.version()), f[0]);
        assertEquals(Long.toString(id), f[1]);
        assertEquals(Integer.toString(MP4.length), f[2]);
        assertEquals(GameAdService.sha256(MP4), f[3]);

        byte[] file = mvc.perform(get("/api/ads/game/" + id + "/file")).andExpect(status().isOk())
            .andExpect(content().contentType("video/mp4")).andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(MP4, file);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE type='GAME_AD_PLAYED'", Integer.class));
    }

    @Test void englishPlayersPendingAndStrangersDoNotGetIt() throws Exception {
        service.play(as(adminId), upload(), ALL);
        assertEquals("", game(englishNick));
        assertEquals("", game(pendingNick));
        assertEquals("", game("NinguemAqui"));
        mvc.perform(get("/api/ads/game").param("character", englishNick)).andExpect(status().isNoContent());
    }

    @Test void playExpiresAfterTheWindow() throws Exception {
        service.play(as(adminId), upload(), ALL);
        service.useClock(Clock.fixed(NOW.plus(GameAdService.PLAY_WINDOW).plusSeconds(1), ZoneOffset.UTC));
        assertEquals(0, service.version());
        assertEquals("", game(memberNick));
        assertFalse(service.view(as(adminId)).playing().live());
    }

    @Test void playingAgainBumpsTheVersion() {
        long id = upload();
        service.play(as(adminId), id, ALL);
        long first = service.version();
        service.play(as(adminId), id, ALL);
        assertTrue(service.version() > first);
    }

    @Test void onlyAdminsManageAndOnlyMp4() {
        assertThrows(AppException.class, () -> service.upload(as(memberId), "x.mp4", MP4));
        assertFalse(service.view(as(memberId)).canManage());
        assertThrows(AppException.class, () -> service.upload(as(adminId), "x.mp4", "not a video".getBytes()));
        long id = upload();
        assertThrows(AppException.class, () -> service.play(as(memberId), id, ALL));
        assertThrows(AppException.class, () -> service.delete(as(memberId), id));
    }

    @Test void listPlaysOnlyForChosenMembersAndNeverForEnglishPlayers() throws Exception {
        String otherNick = nick("Oth");
        member(otherNick, "MEMBRO", "APROVADO");
        long englishId = jdbc.queryForObject("SELECT id FROM member WHERE nickname=?", Long.class, englishNick);
        service.play(as(adminId), upload(), new GameAdService.PlayRequest(false, java.util.List.of(memberId, englishId)));
        assertFalse(game(memberNick).isEmpty());
        assertEquals("", game(otherNick));     // fora da lista
        assertEquals("", game(englishNick));   // na lista, mas English Player
        var playing = service.view(as(adminId)).playing();
        assertFalse(playing.allMembers());
        assertEquals(2, playing.audience().size());
        // A lista sobrevive a reler do banco (reiniciar o backend).
        service.forget();
        assertFalse(game(memberNick).isEmpty());
        assertEquals("", game(otherNick));
        assertThrows(AppException.class, () -> service.play(as(adminId), playing.adId(),
            new GameAdService.PlayRequest(false, java.util.List.of())));
    }

    @Test void allyCharactersFromTheListGetItWithoutBeingMembers() throws Exception {
        long id = upload();
        // Só a lista de aliados (sem membro escolhido): o aliado recebe, o membro de fora da lista não.
        service.play(as(adminId), id, new GameAdService.PlayRequest(false, java.util.List.of(),
            java.util.List.of("  AliadoEnergy ", "")));
        assertFalse(game("aliadoenergy").isEmpty());   // sem diferenciar maiúsculas
        assertEquals("", game("OutroAliado"));
        assertEquals("", game(memberNick));
        assertEquals(java.util.List.of("aliadoenergy"), service.view(as(adminId)).playing().characters());
        service.forget();                                // sobrevive a reler do banco
        assertFalse(game("AliadoEnergy").isEmpty());
        // Junto com "todos os membros": os dois recebem.
        service.play(as(adminId), id, new GameAdService.PlayRequest(true, null, java.util.List.of("AliadoEnergy")));
        assertFalse(game("AliadoEnergy").isEmpty());
        assertFalse(game(memberNick).isEmpty());
        // O status da allyinfo leva a versão do AD.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/ally/game/status")
                .param("character", "AliadoEnergy").content(""))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .string(GameAdService.VERSION_HEADER, Long.toString(service.version())));
        // Sem ninguém (nem membro nem aliado): recusa.
        assertThrows(AppException.class, () -> service.play(as(adminId), id,
            new GameAdService.PlayRequest(false, java.util.List.of(), java.util.List.of(" "))));
    }

    @Test void deletingStopsIt() throws Exception {
        long id = upload();
        service.play(as(adminId), id, ALL);
        service.delete(as(adminId), id);
        assertEquals(0, service.version());
        assertEquals("", game(memberNick));
        mvc.perform(get("/api/ads/game/" + id + "/file")).andExpect(status().isNotFound());
    }
}
