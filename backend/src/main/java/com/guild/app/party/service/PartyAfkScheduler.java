package com.guild.app.party.service;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Instant;

@Component
@RequiredArgsConstructor
public class PartyAfkScheduler {
    private final PartyService parties;
    private final PartyQueueResetService queueReset;

    @Scheduled(fixedDelay=1000)
    public void tick() { parties.expireAfk(Instant.now()); }

    @Scheduled(cron="0 0 18 * * *",zone="America/Sao_Paulo")
    @Scheduled(fixedDelay=60000)
    public void resetQueue() { queueReset.resetDue(Instant.now()); }
}
