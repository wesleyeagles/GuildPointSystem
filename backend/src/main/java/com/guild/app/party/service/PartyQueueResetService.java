package com.guild.app.party.service;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.party.repository.PartyQueueAccessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PartyQueueResetService {
    private static final ZoneId BRT=ZoneId.of("America/Sao_Paulo");
    private final PartyQueueAccessRepository repository;
    private final AuditLogService audit;
    private final PartyBoardBroadcaster broadcaster;

    static Instant latestOpening(Instant now) {
        var local=now.atZone(BRT);
        var date=local.getHour()<18?local.toLocalDate().minusDays(1):local.toLocalDate();
        return date.atTime(18,0).atZone(BRT).toInstant();
    }

    @Transactional
    public void resetDue(Instant now) {
        var opening=latestOpening(now);
        // The shared queue gate and durable audit marker serialize all instances and restarts.
        repository.lockForDailyReset();
        if(repository.alreadyReset(opening)) return;
        int removed=repository.resetBefore(opening);
        audit.log(AuditLogType.PARTY_QUEUE_UPDATED,(Member)null,null,
            Map.of("action","DAILY_RESET","openingAt",opening.toString(),"removed",removed));
        broadcaster.boardChanged();
    }
}
