package com.guild.app.grmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.*;
import com.guild.app.common.exception.*;
import com.guild.app.member.entity.Member;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GrMapTest {
    @TempDir Path root;
    Set<Long> allowed=new HashSet<>(Set.of(10L,20L));
    ObjectMapper json=new ObjectMapper();GrMapService service;MockMvc mvc;
    @BeforeEach void setup()throws Exception{
        JdbcTemplate jdbc=new JdbcTemplate(){
            @Override public <T>T queryForObject(String sql,Class<T> type,Object... args){
                assertTrue(sql.contains("m.suspended_at IS NULL"));assertTrue(sql.contains("m.deleted_at IS NULL"));
                assertTrue(sql.contains("m.profile_complete=true"));assertTrue(sql.contains("m.status='APROVADO'"));
                return type.cast(allowed.contains((Long)args[0]));
            }
        };
        service=new GrMapService(jdbc,json,root.toString());
        mvc=MockMvcBuilders.standaloneSetup(new GrMapController(service)).setControllerAdvice(new GlobalExceptionHandler()).build();
        Path dir=Files.createDirectory(root.resolve("snapshot1"));Map<String,String> hashes=new HashMap<>();
        for(String f:GrMapService.FILES){byte[] b=("private:"+f).getBytes(java.nio.charset.StandardCharsets.UTF_8);Files.write(dir.resolve(f),b);hashes.put(f,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)));}
        Files.writeString(dir.resolve("manifest.json"),json.writeValueAsString(Map.of("schema",1,"map",55,"files",hashes)));
        Files.writeString(root.resolve("current.txt"),"snapshot1");
    }
    void login(long id,String nick){Member m=new Member();m.setId(id);m.setNickname(nick);m.setRole(Role.ADMINISTRADOR);m.setStatus(MemberStatus.APROVADO);m.setProfileComplete(true);var p=new MemberPrincipal(m);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p,"",p.getAuthorities()));}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void anonymousDenied()throws Exception{mvc.perform(get("/api/private/gr-map/current")).andExpect(status().isUnauthorized());}
    @Test void authorizationIsIdBasedAndAppliesToEveryAsset()throws Exception{
        login(30L,"meow"); // matching nickname and administrator role do not grant anything
        mvc.perform(get("/api/private/gr-map/access")).andExpect(jsonPath("$.canView").value(false));
        mvc.perform(get("/api/private/gr-map/current")).andExpect(status().isForbidden());
        for(String f:GrMapService.FILES)mvc.perform(get("/api/private/gr-map/snapshots/snapshot1/"+f)).andExpect(status().isForbidden());
        for(long id:List.of(10L,20L)){
            login(id,"eligible");mvc.perform(get("/api/private/gr-map/current")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store"));
            for(String f:GrMapService.FILES)mvc.perform(get("/api/private/gr-map/snapshots/snapshot1/"+f)).andExpect(status().isOk());
        }
        allowed.remove(20L);mvc.perform(get("/api/private/gr-map/snapshots/snapshot1/data.js")).andExpect(status().isForbidden());
    }
    @Test void rejectsPathsCorruptionAndUnconfiguredRoot()throws Exception{
        login(10L,"meow");
        assertThrows(AppException.class,()->service.asset(10L,"../outside","data.js"));
        assertThrows(AppException.class,()->service.asset(10L,"snapshot1","../manifest.json"));
        Files.writeString(root.resolve("snapshot1/data.js"),"tampered");
        mvc.perform(get("/api/private/gr-map/snapshots/snapshot1/data.js")).andExpect(status().isServiceUnavailable());
        assertFalse(service.allowed(99L));
        Files.writeString(root.resolve("current.txt"),"nonexistent");
        assertThrows(AppException.class,()->service.current(10L));
    }
}
