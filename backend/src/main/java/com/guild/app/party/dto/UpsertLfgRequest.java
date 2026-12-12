package com.guild.app.party.dto;

import com.guild.app.common.enums.PartyKind;
import jakarta.validation.constraints.Size;

/** {@code kind} null = keep the current list (EXP for a new entry); another kind moves the member to that list. */
public record UpsertLfgRequest(@Size(max = 200) String note, PartyKind kind) {
    public UpsertLfgRequest(String note) {
        this(note, null);
    }
}
