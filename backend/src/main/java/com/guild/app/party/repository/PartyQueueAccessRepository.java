package com.guild.app.party.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;

@Repository
@RequiredArgsConstructor
public class PartyQueueAccessRepository {
    private final JdbcTemplate jdbc;
    public record Override(Boolean open,Instant until) {}

    public Override read(boolean lock) {
        // Entradas compartilham a trava; abrir/fechar aguarda as entradas em andamento.
        return jdbc.queryForObject("SELECT lfg_locked,lfg_override_until FROM party_settings WHERE id=1" + (lock ? " FOR SHARE" : ""),
            (rs,n)->new Override(rs.getTimestamp(2)==null?null:!rs.getBoolean(1),rs.getTimestamp(2)==null?null:rs.getTimestamp(2).toInstant()));
    }
    public void update(boolean open,Instant until,Long actorId) {
        jdbc.update("UPDATE party_settings SET lfg_locked=?,lfg_override_until=?,updated_by_id=?,updated_at=now() WHERE id=1",!open,Timestamp.from(until),actorId);
    }

    public void lockForDailyReset() {
        jdbc.queryForObject("SELECT id FROM party_settings WHERE id=1 FOR UPDATE",Integer.class);
    }

    public boolean alreadyReset(Instant opening) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM audit_log WHERE type='PARTY_QUEUE_UPDATED'
                AND payload->>'action'='DAILY_RESET' AND payload->>'openingAt'=?)
            """,Boolean.class,opening.toString()));
    }

    public int resetBefore(Instant opening) {
        var cutoff=Timestamp.from(opening);
        jdbc.update("""
            UPDATE member SET party_priority_points=0 WHERE id IN
                (SELECT member_id FROM party_lfg WHERE created_at<?)
            """,cutoff);
        return jdbc.update("DELETE FROM party_lfg WHERE created_at<?",cutoff);
    }
}
