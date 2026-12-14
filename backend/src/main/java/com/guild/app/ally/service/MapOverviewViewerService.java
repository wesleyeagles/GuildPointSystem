package com.guild.app.ally.service;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.log.service.AuditLogService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Quem vê o Mapa Geral além de Líder/Administrador (que sempre veem): personagens liberados pelo Admin, pelo nome no
 * jogo. Serve para os líderes das guilds aliadas (DLL allyinfo, sem conta no site) e para membros nossos.
 */
@Service
public class MapOverviewViewerService {
    public static final int MAX_VIEWERS = 50;
    private static final Pattern NAME = Pattern.compile("[\\x21-\\x7e]{1,16}");

    private final JdbcTemplate jdbc;
    private final AuditLogService audit;
    private volatile Set<String> cache;

    public MapOverviewViewerService(JdbcTemplate jdbc, AuditLogService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public record Viewer(long id, String name, String note, Instant createdAt) {}
    public record NewViewer(String name, String note) {}

    /** Personagem está na lista (sem diferenciar maiúsculas; cache até a lista mudar). */
    public boolean isViewer(String character) {
        if (character == null || character.isBlank()) return false;
        Set<String> current = cache;
        if (current == null) {
            current = jdbc.queryForList("SELECT lower(character_name) FROM map_overview_viewer", String.class)
                .stream().collect(Collectors.toUnmodifiableSet());
            cache = current;
        }
        return current.contains(character.strip().toLowerCase(Locale.ROOT));
    }

    @Transactional(readOnly = true)
    public List<Viewer> list() {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        return viewers();
    }

    private List<Viewer> viewers() {
        return jdbc.query("SELECT id, character_name, note, created_at FROM map_overview_viewer ORDER BY lower(character_name)",
            (r, n) -> new Viewer(r.getLong(1), r.getString(2), r.getString(3), r.getTimestamp(4).toInstant()));
    }

    @Transactional
    public List<Viewer> add(NewViewer body) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        MemberPrincipal actor = SecurityUtils.currentMember();
        String name = body == null || body.name() == null ? "" : body.name().strip();
        if (!NAME.matcher(name).matches())
            throw new AppException("Nome do personagem: até 16 letras, números ou símbolos, sem espaço.", HttpStatus.BAD_REQUEST);
        String note = body.note() == null || body.note().isBlank() ? null : body.note().strip();
        if (note != null && note.length() > 60) note = note.substring(0, 60);
        Integer total = jdbc.queryForObject("SELECT count(*) FROM map_overview_viewer", Integer.class);
        if (total != null && total >= MAX_VIEWERS) throw new AppException("Lista cheia.", HttpStatus.BAD_REQUEST);
        if (isViewer(name)) throw new AppException("Esse personagem já está na lista.", HttpStatus.CONFLICT);
        jdbc.update("INSERT INTO map_overview_viewer(character_name, note, created_by) VALUES(?, ?, ?)", name, note, actor.getId());
        cache = null;
        var payload = new HashMap<String, Object>(Map.of("character", name));
        if (note != null) payload.put("note", note);
        audit.log(AuditLogType.MAP_OVERVIEW_VIEWER_UPDATED, actor, null, payload);
        return viewers();
    }

    @Transactional
    public List<Viewer> remove(long id) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        MemberPrincipal actor = SecurityUtils.currentMember();
        String name = jdbc.query("SELECT character_name FROM map_overview_viewer WHERE id=?", (r, n) -> r.getString(1), id)
            .stream().findFirst().orElseThrow(() -> new AppException("Personagem não encontrado.", HttpStatus.NOT_FOUND));
        jdbc.update("DELETE FROM map_overview_viewer WHERE id=?", id);
        cache = null;
        audit.log(AuditLogType.MAP_OVERVIEW_VIEWER_UPDATED, actor, null,
            Map.of("character", name, "removed", true));
        return viewers();
    }
}
