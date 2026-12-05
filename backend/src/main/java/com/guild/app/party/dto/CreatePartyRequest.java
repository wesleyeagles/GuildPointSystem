package com.guild.app.party.dto;

import com.guild.app.common.enums.PartyKind;
import com.guild.app.common.enums.PartyMap;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code kind} null = EXP. */
public record CreatePartyRequest(
        @NotNull PartyMap map,
        @Size(max = 200) String spot,
        PartyKind kind
) {
    public CreatePartyRequest(PartyMap map, String spot) {
        this(map, spot, null);
    }
}
