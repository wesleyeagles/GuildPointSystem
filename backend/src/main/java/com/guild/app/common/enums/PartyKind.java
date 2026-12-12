package com.guild.app.common.enums;

/** Which board a PT or a waiting-list entry belongs to: EXP (farm) or BD (Battle Dungeon). */
public enum PartyKind {
    EXP,
    BD;

    public static PartyKind orDefault(PartyKind kind) {
        return kind != null ? kind : EXP;
    }

    public String label() {
        return this == BD ? "BD" : "Exp";
    }
}
