package com.guild.app.party.service;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.party.repository.PartyQueueAccessRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.time.Instant;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PartyQueueResetServiceTest {
    @ParameterizedTest
    @CsvSource({
        "2026-11-28T20:59:59Z,2026-11-27T21:00:00Z",
        "2026-11-28T21:00:00Z,2026-11-28T21:00:00Z",
        "2026-11-29T02:59:59Z,2026-11-28T21:00:00Z",
        "2026-11-29T09:00:00Z,2026-11-28T21:00:00Z"
    })
    void usesLatestEighteenInBrasilia(String now,String opening) {
        assertEquals(Instant.parse(opening),PartyQueueResetService.latestOpening(Instant.parse(now)));
    }

    @Test void locksBeforeCheckingAndPublishesOnlyOneResetPerOpening() {
        var repository=mock(PartyQueueAccessRepository.class);
        var audit=mock(AuditLogService.class);
        var board=mock(PartyBoardBroadcaster.class);
        var service=new PartyQueueResetService(repository,audit,board);
        var opening=Instant.parse("2026-11-28T21:00:00Z");
        when(repository.alreadyReset(opening)).thenReturn(false,true);
        when(repository.resetBefore(opening)).thenReturn(3);
        service.resetDue(opening.plusSeconds(120));
        service.resetDue(opening.plusSeconds(180));
        var order=inOrder(repository,audit,board);
        order.verify(repository).lockForDailyReset();
        order.verify(repository).alreadyReset(opening);
        order.verify(repository).resetBefore(opening);
        order.verify(audit).log(AuditLogType.PARTY_QUEUE_UPDATED,(Member)null,null,
            Map.of("action","DAILY_RESET","openingAt",opening.toString(),"removed",3));
        order.verify(board).boardChanged();
        order.verify(repository).lockForDailyReset();
        order.verify(repository).alreadyReset(opening);
        verifyNoMoreInteractions(repository,audit,board);
    }
}
