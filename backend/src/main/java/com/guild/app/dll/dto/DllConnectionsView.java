package com.guild.app.dll.dto;

import java.time.Instant;
import java.util.List;

/** Administrative snapshot only; never include these addresses in public status DTOs. */
public record DllConnectionsView(Instant queriedAt, int windowSeconds, int characterCount,
                                 List<Group> groups) {
    public record Character(String characterName, String dllVersion, Instant lastUploadAt) {}
    public record Group(String ip, int characterCount, List<Character> characters) {}
}
