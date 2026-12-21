package com.guild.app.notice.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.common.exception.AppException;
import com.guild.app.item.dto.ItemResponse;
import com.guild.app.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Avisos guardados para um membro: o site mostra numa janela até ele clicar em "Entendi". */
@Service
@RequiredArgsConstructor
public class MemberNoticeService {

    public static final String AUCTION_REFUND = "AUCTION_REFUND";

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final WebSocketPublisher webSocketPublisher;

    public record Notice(long id, String type, Map<String, Object> payload, Instant createdAt) {}

    @Transactional
    public long create(long memberId, String type, Map<String, Object> payload) {
        Long id = jdbc.queryForObject(
                "INSERT INTO member_notice(member_id, type, payload) VALUES (?, ?, ?::jsonb) RETURNING id",
                Long.class, memberId, type, toJson(payload));
        // Quem está com o site aberto recebe na hora; os outros veem ao entrar.
        webSocketPublisher.publishMemberNotice(memberId, Map.of("type", "NOTICE", "id", id));
        return id;
    }

    /** Avisos ainda não vistos, do mais antigo ao mais novo. */
    @Transactional(readOnly = true)
    public List<Notice> unseen(long memberId) {
        var notices = jdbc.query("""
                SELECT id, type, payload::text AS payload, created_at FROM member_notice
                WHERE member_id = ? AND seen_at IS NULL ORDER BY created_at, id
                """, (rs, i) -> new Notice(rs.getLong("id"), rs.getString("type"),
                        fromJson(rs.getString("payload")), rs.getTimestamp("created_at").toInstant()),
                memberId);
        return notices.stream().map(this::withIcons).toList();
    }

    @Transactional
    public void markSeen(long id, long memberId) {
        int updated = jdbc.update("UPDATE member_notice SET seen_at = now() WHERE id = ? AND member_id = ? AND seen_at IS NULL",
                id, memberId);
        if (updated == 0) throw new AppException("Aviso não encontrado.", HttpStatus.NOT_FOUND);
    }

    /** Leilões excluídos não têm mais o item ligado: o ícone vem do item com o mesmo nome. */
    @SuppressWarnings("unchecked")
    private Notice withIcons(Notice notice) {
        if (!AUCTION_REFUND.equals(notice.type()) || !(notice.payload().get("lots") instanceof List<?> lots)) return notice;
        var enriched = new ArrayList<Map<String, Object>>();
        for (Object o : lots) {
            if (!(o instanceof Map<?, ?> raw)) continue;
            var lot = new LinkedHashMap<>((Map<String, Object>) raw);
            String firstItem = String.valueOf(lot.getOrDefault("items", "")).split(", ")[0];
            var icon = iconByItemName(firstItem);
            if (icon != null) lot.put("gameIcon", icon);
            enriched.add(lot);
        }
        var payload = new LinkedHashMap<>(notice.payload());
        payload.put("lots", enriched);
        return new Notice(notice.id(), notice.type(), payload, notice.createdAt());
    }

    private ItemResponse.GameIcon iconByItemName(String name) {
        if (name == null || name.isBlank()) return null;
        var icons = jdbc.query("""
                SELECT l.category, l.game_index, l.game_code, l.icon_id, l.sprite_sheet, l.sprite_cols
                FROM item i JOIN game_lua_item l ON l.game_code = i.game_code
                WHERE i.name = ? ORDER BY i.id DESC LIMIT 1
                """, (rs, i) -> new ItemResponse.GameIcon(rs.getString("category"), rs.getInt("game_index"),
                        rs.getString("game_code"), rs.getInt("icon_id"), rs.getString("sprite_sheet"),
                        rs.getInt("sprite_cols")), name);
        return icons.isEmpty() ? null : icons.get(0);
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> fromJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
