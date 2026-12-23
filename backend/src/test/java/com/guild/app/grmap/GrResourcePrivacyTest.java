package com.guild.app.grmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.*;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.entity.AuditLog;
import com.guild.app.log.repository.AuditLogRepository;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.raid.service.RaidAccessService;
import com.guild.app.resource.service.ResourceSpawnService;
import com.guild.app.websocket.WebSocketAuthInterceptor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.jdbc.core.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.lang.reflect.Proxy;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GrResourcePrivacyTest {
    final Set<Long> allowed=new HashSet<>(Set.of(10L,20L));
    final Map<Long,Member> accounts=new LinkedHashMap<>();
    GrMapService access;
    ResourceSpawnService service;

    @BeforeEach void setup() {
        for(long id:new long[]{10,20,30}) {
            Member m=new Member();m.setId(id);m.setNickname(id==10?"meow":id==20?"Assassino":"other-admin");
            m.setRole(id==30?Role.ADMINISTRADOR:Role.MEMBRO);m.setStatus(MemberStatus.APROVADO);m.setProfileComplete(true);
            m.setEmail("member"+id+"@test.local");accounts.put(id,m);
        }
        JdbcTemplate jdbc=new JdbcTemplate(){
            @Override public <T>T queryForObject(String sql,Class<T> type,Object... args) {
                if(sql.contains("gr_map_viewer"))return type.cast(allowed.contains((Long)args[0]));
                if(sql.contains("gr_tracker"))return type.cast(true);
                if(type==Long.class)return type.cast(0L);
                if(type==Double.class || type==java.sql.Timestamp.class)return null;
                throw new AssertionError("Unexpected query: "+sql);
            }
            @Override public <T>List<T> query(String sql,RowMapper<T> row,Object... args){return List.of();}
            @Override public <T>List<T> query(String sql,RowMapper<T> row){return List.of();}
            @Override public void query(String sql,RowCallbackHandler row){}
            @Override public void query(String sql,RowCallbackHandler row,Object... args){}
        };
        MemberRepository members=(MemberRepository)Proxy.newProxyInstance(MemberRepository.class.getClassLoader(),new Class<?>[]{MemberRepository.class},(proxy,method,args)->switch(method.getName()){
            case "findById" -> Optional.ofNullable(accounts.get((Long)args[0]));
            case "findByGameCharacter" -> accounts.values().stream().filter(m->m.getNickname().equalsIgnoreCase((String)args[0])).toList();
            case "existsById" -> accounts.containsKey((Long)args[0]);
            default -> throw new AssertionError("Unexpected member operation: "+method.getName());
        });
        access=new GrMapService(jdbc,new ObjectMapper(),"");
        service=new ResourceSpawnService(jdbc,members,null,null,access,new com.guild.app.newyear.EventMobService());
    }
    MemberPrincipal principal(long id){return new MemberPrincipal(accounts.get(id));}
    UsernamePasswordAuthenticationToken auth(long id){var p=principal(id);return new UsernamePasswordAuthenticationToken(p,null,p.getAuthorities());}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}

    @Test void adminRoleDoesNotExposeHistoryStatsSpawnsOrPrivateOverview() {
        var admin=principal(30);
        assertThrows(AppException.class,()->service.history(55,0,10,admin));
        assertThrows(AppException.class,()->service.stats(55,7,admin));
        assertThrows(AppException.class,()->service.spawns(55,admin));
        assertTrue(service.overview(admin).maps().stream().noneMatch(m->m.code()==55));
        assertTrue(service.overview(admin).grTrackers().isEmpty());
        assertThrows(AppException.class,()->service.updateGrAccess(List.of(30L),admin));
        assertDoesNotThrow(()->service.spawns(10,admin));
    }

    @Test void bothAllowedIdsCanViewWithoutAdminAndRevocationTakesEffect() {
        for(long id:new long[]{10,20}) {
            assertDoesNotThrow(()->service.history(55,0,10,principal(id)));
            assertDoesNotThrow(()->service.spawns(55,principal(id)));
            assertDoesNotThrow(()->service.stats(55,7,principal(id)));
            assertEquals(List.of(55),service.overview(principal(id)).maps().stream().map(ResourceSpawnService.MapView::code).toList());
        }
        allowed.remove(20L);
        assertThrows(AppException.class,()->service.spawns(55,principal(20)));
        assertFalse(service.overview(principal(20)).canView());
    }

    @Test void privatePermissionAuditIsPersistedWithoutPublicBroadcast() {
        var saved=new ArrayList<AuditLog>();
        AuditLogRepository repository=(AuditLogRepository)Proxy.newProxyInstance(AuditLogRepository.class.getClassLoader(),new Class<?>[]{AuditLogRepository.class},(proxy,method,args)->{
            if(!method.getName().equals("save"))throw new AssertionError("Unexpected audit operation");
            var row=(AuditLog)args[0];saved.add(row);return row;
        });
        // A broadcast would access the absent publisher and fail this test.
        var audit=new AuditLogService(repository,null,null);
        var row=assertDoesNotThrow(()->audit.log(AuditLogType.RESOURCE_ACCESS_UPDATED,accounts.get(10L),null,Map.of("scope","GR","trackers",List.of("meow","Assassino"))));
        assertEquals(List.of(row),saved);
    }

    @Test void nicknameOnlyOrOtherAccountCannotReadPrivateGamePoints() {
        assertEquals("A\t0\n",service.game("meow",55,0,""));
        SecurityContextHolder.getContext().setAuthentication(auth(30));
        assertEquals("A\t0\n",service.game("meow",55,0,""));
        SecurityContextHolder.getContext().setAuthentication(auth(20));
        assertEquals("A\t0\n",service.game("meow",55,0,""));
        SecurityContextHolder.getContext().setAuthentication(auth(10));
        assertTrue(service.game("meow",55,0,"").startsWith("A\t1\n"));
        allowed.remove(10L);
        assertEquals("A\t0\n",service.game("meow",55,0,""));
    }

    @Test void privateWebSocketAndBroadSubscriptionsDoNotBypassTheAllowlist() {
        var beans=new DefaultListableBeanFactory();beans.registerSingleton("grAccess",access);
        var interceptor=new WebSocketAuthInterceptor(null,null,beans.getBeanProvider(RaidAccessService.class),beans.getBeanProvider(GrMapService.class));
        for(long id:new long[]{10,20,30}) {
            var headers=StompHeaderAccessor.create(StompCommand.SUBSCRIBE);headers.setDestination("/topic/resources/55");headers.setUser(auth(id));headers.setLeaveMutable(true);
            var message=MessageBuilder.createMessage(new byte[0],headers.getMessageHeaders());
            if(id==30)assertThrows(IllegalStateException.class,()->interceptor.preSend(message,null));
            else assertNotNull(interceptor.preSend(message,null));
        }
        var headers=StompHeaderAccessor.create(StompCommand.SUBSCRIBE);headers.setDestination("/topic/**");headers.setUser(auth(30));headers.setLeaveMutable(true);
        var message=MessageBuilder.createMessage(new byte[0],headers.getMessageHeaders());
        assertThrows(IllegalStateException.class,()->interceptor.preSend(message,null));
    }
}
