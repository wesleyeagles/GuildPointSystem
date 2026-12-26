package com.guild.app.characterstatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.auth.security.JwtService;
import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.characterstatus.dto.CharacterStatusIngestRequest;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.websocket.WebSocketPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "guild.sync.enforce-from=2099-01-01T00:00:00Z")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UploadIpTest {
    @Autowired MockMvc mvc;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired JwtService jwt;
    @MockitoBean WebSocketPublisher ws;
    String name() { return "Ip" + UUID.randomUUID().toString().replace("-", "").substring(0, 9); }
    long member(String nick, String role) {
        return jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true) RETURNING id", Long.class, nick, role);
    }
    String token(long id) {return "Bearer " + jwt.generateToken(new MemberPrincipal(members.findById(id).orElseThrow()));}
    void upload(String nick, long gid, String ip) throws Exception {
        var body = new CharacterStatusIngestRequest(gid,nick,50,1f,10,10,1,1,1,1);
        mvc.perform(post("/api/character-status/ingest").with(r -> {r.setRemoteAddr(ip);return r;})
                .header("User-Agent","CerberusBags/1.52.1").contentType("application/json").content(json.writeValueAsBytes(body)))
                .andExpect(status().isNoContent());
    }
    @Test void recordsTheSourceIpWithoutLeakingIt() throws Exception {
        String a=name(),b=name();long aId=member(a,"MEMBRO"),bId=member(b,"MEMBRO");
        upload(a,9,"203.0.113.7");upload(b,9,"203.0.113.7");upload(b,9,"198.51.100.6");
        String publicBody=mvc.perform(get("/api/character-status/ranking").header("Authorization",token(aId)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(publicBody.contains("203.0.113.7"));assertFalse(publicBody.contains("uploadIp"));
        verify(ws,atLeastOnce()).publishCharacterStatus(argThat(s -> s instanceof com.guild.app.characterstatus.dto.CharacterStatusView v && v.characterName().equals(a)));
        entityManager.flush();
        assertEquals("198.51.100.6",jdbc.queryForObject("SELECT upload_ip FROM character_status WHERE member_id=? AND gid=9",String.class,bId));
    }
    @Test void aLocalAddressIsNotKept() throws Exception {
        String nick=name();long id=member(nick,"MEMBRO");upload(nick,9,"203.0.113.7");upload(nick,9,"127.0.0.1");
        entityManager.flush();
        assertNull(jdbc.queryForObject("SELECT upload_ip FROM character_status WHERE member_id=? AND gid=9",String.class,id));
    }
}
