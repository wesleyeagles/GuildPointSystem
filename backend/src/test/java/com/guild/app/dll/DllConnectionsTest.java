package com.guild.app.dll;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.auth.security.JwtService;
import com.guild.app.auth.security.MemberPrincipal;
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
import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "guild.sync.enforce-from=2099-01-01T00:00:00Z")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DllConnectionsTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    @MockitoBean WebSocketPublisher ws;
    String nick() { return "Ip"+UUID.randomUUID().toString().replace("-", "").substring(0,9); }
    long member(String role) {
        if (role.equals("LIDER")) jdbc.update("UPDATE member SET role='ADMINISTRADOR' WHERE role='LIDER'");
        return jdbc.queryForObject("INSERT INTO member(nickname,role,status,profile_complete) VALUES(?,?,'APROVADO',true) RETURNING id",Long.class,nick(),role);
    }
    String token(long id) { return "Bearer "+jwt.generateToken(new MemberPrincipal(members.findById(id).orElseThrow())); }
    void row(long member, long gid, String name, String ip, int secondsAgo) {
        jdbc.update("""
            INSERT INTO character_status(member_id,gid,character_name,level,exp_percent,hp,hp_max,fp,fp_max,sp,sp_max,dll_version,upload_ip,updated_at)
            VALUES(?,?,?,50,0,10,10,10,10,10,10,'2.11.0',?,?)
            """,member,gid,name,ip,Timestamp.from(Instant.now().minusSeconds(secondsAgo)));
    }
    @Test void administratorsAndLeadersCanReadButOtherRolesCannot() throws Exception {
        for(String role:new String[]{"MEMBRO","MODERADOR"})
            mvc.perform(get("/api/dll/connections").header("Authorization",token(member(role)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/dll/connections")).andExpect(status().isUnauthorized());
        for(String role:new String[]{"ADMINISTRADOR","LIDER"})
            mvc.perform(get("/api/dll/connections").header("Authorization",token(member(role))))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void snapshotDeduplicatesCharactersAndDropsStaleMissingAndUnapprovedData() throws Exception {
        jdbc.update("DELETE FROM character_status");
        long owner=member("MEMBRO"), second=member("MEMBRO");
        String first=nick(), other=nick(), gone=nick(), missing=nick();
        row(owner,1,first,"203.0.113.1",30);
        row(second,2,first.toLowerCase(),"203.0.113.2",10);
        row(owner,3,other,"203.0.113.2",20);
        row(owner,4,gone,"203.0.113.2",181);
        row(owner,5,missing,"203.0.113.2",20);
        row(owner,6,missing,null,5);
        long pending=member("MEMBRO");
        jdbc.update("UPDATE member SET status='PENDENTE' WHERE id=?",pending);
        row(pending,7,nick(),"203.0.113.2",5);
        var result=mvc.perform(get("/api/dll/connections").header("Authorization",token(member("ADMINISTRADOR"))))
                .andExpect(status().isOk()).andReturn().getResponse();
        var body=json.readTree(result.getContentAsString());
        assertEquals(180,body.get("windowSeconds").asInt());
        assertEquals(2,body.get("characterCount").asInt());
        assertEquals(1,body.get("groups").size());
        assertEquals("203.0.113.2",body.at("/groups/0/ip").asText());
        assertEquals(2,body.at("/groups/0/characters").size());
        assertFalse(result.getContentAsString().contains(gone));
        assertFalse(result.getContentAsString().contains(missing));
        verifyNoInteractions(ws);
    }
    @Test void unapprovedOrIncompleteAdministratorsCannotReadAddresses() throws Exception {
        long pending=member("ADMINISTRADOR"), incomplete=member("ADMINISTRADOR");
        jdbc.update("UPDATE member SET status='PENDENTE' WHERE id=?",pending);
        jdbc.update("UPDATE member SET profile_complete=false WHERE id=?",incomplete);
        for(long id:new long[]{pending,incomplete})
            mvc.perform(get("/api/dll/connections").header("Authorization",token(id))).andExpect(status().isForbidden());
    }
}
