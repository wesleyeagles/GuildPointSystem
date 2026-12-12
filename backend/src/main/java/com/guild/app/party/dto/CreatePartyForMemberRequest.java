package com.guild.app.party.dto;

import com.guild.app.common.enums.PartyKind;
import com.guild.app.common.enums.PartyMap;
import jakarta.validation.constraints.NotNull;

/** {@code kind} null = EXP. */
public record CreatePartyForMemberRequest(
        @NotNull PartyMap map,
        @NotNull Long leaderMemberId,
        PartyKind kind) {
    public CreatePartyForMemberRequest(PartyMap map, Long leaderMemberId) {
        this(map, leaderMemberId, null);
    }
}
