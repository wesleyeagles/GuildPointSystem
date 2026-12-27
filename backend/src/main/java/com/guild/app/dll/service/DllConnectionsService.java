package com.guild.app.dll.service;

import com.guild.app.characterstatus.entity.CharacterStatus;
import com.guild.app.characterstatus.repository.CharacterStatusRepository;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.common.exception.AppException;
import org.springframework.http.HttpStatus;
import com.guild.app.dll.dto.DllConnectionsView;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DllConnectionsService {
    private final CharacterStatusRepository statuses;
    private static final int WINDOW_SECONDS = 180;

    @Transactional(readOnly = true)
    public DllConnectionsView snapshot() {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        var caller = SecurityUtils.currentMember();
        if (caller.getStatus() != MemberStatus.APROVADO || !caller.isProfileComplete()) {
            throw new AppException("Você não tem permissão para esta ação.", HttpStatus.FORBIDDEN);
        }
        Instant now = Instant.now();
        Map<String, CharacterStatus> latest = new HashMap<>();
        Comparator<CharacterStatus> order = Comparator.comparing(CharacterStatus::getUpdatedAt)
                .thenComparing(CharacterStatus::getId);
        for (var status : statuses.findByUpdatedAtAfter(now.minusSeconds(WINDOW_SECONDS))) {
            if (status.getMember().getStatus() != MemberStatus.APROVADO || status.getUpdatedAt().isAfter(now)) continue;
            String name = status.getCharacterName().trim().toLowerCase(Locale.ROOT);
            if (name.isEmpty()) continue;
            latest.merge(name, status, (a, b) -> order.compare(a, b) >= 0 ? a : b);
        }
        // Deduplicate before dropping missing IPs: never reuse an older address for this character.
        var grouped = latest.values().stream().filter(s -> s.getUploadIp() != null && !s.getUploadIp().isBlank())
                .collect(java.util.stream.Collectors.groupingBy(CharacterStatus::getUploadIp));
        var groups = grouped.entrySet().stream().map(entry -> {
            var characters = entry.getValue().stream()
                    .sorted(Comparator.comparing(CharacterStatus::getCharacterName, String.CASE_INSENSITIVE_ORDER))
                    .map(s -> new DllConnectionsView.Character(s.getCharacterName().trim(), s.getDllVersion(), s.getUpdatedAt()))
                    .toList();
            return new DllConnectionsView.Group(entry.getKey(), characters.size(), characters);
        }).sorted(Comparator.comparingInt(DllConnectionsView.Group::characterCount).reversed()
                .thenComparing(DllConnectionsView.Group::ip)).toList();
        return new DllConnectionsView(now, WINDOW_SECONDS, groups.stream().mapToInt(DllConnectionsView.Group::characterCount).sum(), groups);
    }
}
