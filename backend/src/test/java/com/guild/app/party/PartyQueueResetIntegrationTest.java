package com.guild.app.party;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.PartyMap;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.party.dto.CreatePartyRequest;
import com.guild.app.party.service.PartyQueueResetService;
import com.guild.app.party.service.PartyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PartyQueueResetIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired PartyService parties;
    @Autowired PartyQueueResetService reset;

    long member(String role,int priority) {
        return jdbc.queryForObject("""
            INSERT INTO member(nickname,role,status,profile_complete,points,party_priority_points)
            VALUES(?,?,'APROVADO',true,333,?) RETURNING id
            """,Long.class,"reset-"+UUID.randomUUID(),role,priority);
    }
    void queue(long id,Instant time) {
        jdbc.update("""
            INSERT INTO party_lfg(member_id,created_at,queue_order,last_unanswered_at,afk_since)
            VALUES(?,?,nextval('party_lfg_order_seq'),?,?)
            """,id,Timestamp.from(time),Timestamp.from(time),Timestamp.from(time));
    }
    int waiting(long id) { return jdbc.queryForObject("SELECT count(*) FROM party_lfg WHERE member_id=?",Integer.class,id); }
    int priority(long id) { return jdbc.queryForObject("SELECT party_priority_points FROM member WHERE id=?",Integer.class,id); }

    @Test void resetsAtEighteenOnlyOncePreservingNewEntriesPartiesAndGuildPoints() {
        var opening=Instant.parse("2050-01-02T21:00:00Z");
        long old=member("MEMBRO",4),fresh=member("MEMBRO",7),admin=member("ADMINISTRADOR",0);
        parties.createParty(new CreatePartyRequest(PartyMap.ELAN,"Daily reset"),new MemberPrincipal(members.findById(admin).orElseThrow()));
        var membership=jdbc.queryForMap("SELECT party_id,joined_at FROM party_member WHERE member_id=?",admin);
        queue(old,opening.minusSeconds(120));queue(fresh,opening);

        reset.resetDue(opening.minusSeconds(1));
        assertEquals(1,waiting(old));assertEquals(4,priority(old));
        reset.resetDue(opening);
        assertEquals(0,waiting(old));assertEquals(0,priority(old));
        assertEquals(1,waiting(fresh));assertEquals(7,priority(fresh));
        assertEquals(333,jdbc.queryForObject("SELECT points FROM member WHERE id=?",Integer.class,old));
        assertEquals(membership,jdbc.queryForMap("SELECT party_id,joined_at FROM party_member WHERE member_id=?",admin));

        // A later scheduler, another instance or a restart cannot erase the new daily queue.
        reset.resetDue(opening.plusSeconds(90));
        assertEquals(1,waiting(fresh));assertEquals(7,priority(fresh));
        assertEquals(1,jdbc.queryForObject("""
            SELECT count(*) FROM audit_log WHERE type='PARTY_QUEUE_UPDATED'
                AND payload->>'action'='DAILY_RESET' AND payload->>'openingAt'=?
            """,Integer.class,opening.toString()));
        reset.resetDue(opening.plusSeconds(86400));
        assertEquals(0,waiting(fresh));assertEquals(0,priority(fresh));
        assertEquals(membership,jdbc.queryForMap("SELECT party_id,joined_at FROM party_member WHERE member_id=?",admin));
    }

    @Test void catchesUpAMissedOpeningWithoutRemovingSomeoneWhoJoinedAfterIt() {
        var opening=Instant.parse("2050-02-01T21:00:00Z");
        long old=member("MEMBRO",3),fresh=member("MEMBRO",2);
        queue(old,opening.minusSeconds(1));queue(fresh,opening.plusSeconds(1));
        reset.resetDue(opening.plusSeconds(3600));
        assertEquals(0,waiting(old));assertEquals(0,priority(old));
        assertEquals(1,waiting(fresh));assertEquals(2,priority(fresh));
    }
}
