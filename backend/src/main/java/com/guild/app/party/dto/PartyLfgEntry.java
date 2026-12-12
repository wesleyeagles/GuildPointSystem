package com.guild.app.party.dto;

import java.time.Instant;

public record PartyLfgEntry(
        Long memberId,
        com.guild.app.common.enums.PartyKind kind,
        String nickname,
        String className,
        String classImageUrl,
        int level,
        Float expPercent,
        String note,
        Instant createdAt,
        int priorityPoints,
        long queueOrder,
        Instant lastUnansweredAt,
        Instant afkSince,
        java.time.LocalDate blockedForSellUntil
) {}
