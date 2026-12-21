package com.guild.app.auction.service;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.PointsModality;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.notice.service.MemberNoticeService;
import com.guild.app.points.service.PointsService;
import com.guild.app.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Devolve ao vencedor os pontos de leilões ganhos que foram excluídos (a exclusão não mexe nos pontos).
 * Os dados vêm dos logs, porque o leilão excluído não existe mais: AUCTION_DELETED (itens, vencedor, quem
 * excluiu) e AUCTION_CLOSED (quanto foi cobrado e quando). Cada leilão vira um ajuste "Reversão" no histórico
 * do membro e um log de pontos; cada membro recebe um aviso com a soma e a lista dos leilões.
 * Um leilão nunca é devolvido duas vezes (o log guarda refundAuctionId).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuctionRefundService {

    private final JdbcTemplate jdbc;
    private final MemberRepository memberRepository;
    private final PointsService pointsService;
    private final AuditLogService auditLogService;
    private final MemberNoticeService noticeService;
    private final WebSocketPublisher webSocketPublisher;

    /** Um leilão excluído com vencedor, como os logs o descrevem. */
    record DeletedLot(long auctionId, String items, long winnerId, long charged, Instant wonAt,
                      long deletedById, String deletedBy, String deletedByDiscordId) {}

    public record Result(int refundedAuctions, int members, long totalPoints, List<String> skipped) {}

    @Transactional
    public Result refundDeleted(Collection<Long> auctionIds) {
        var skipped = new ArrayList<String>();
        var byWinner = new LinkedHashMap<Long, List<DeletedLot>>();
        for (long id : new TreeSet<>(auctionIds)) {
            var lot = load(id, skipped);
            if (lot != null) byWinner.computeIfAbsent(lot.winnerId(), k -> new ArrayList<>()).add(lot);
        }

        int auctions = 0;
        int members = 0;
        long total = 0;
        for (var entry : byWinner.entrySet()) {
            var winner = memberRepository.findById(entry.getKey()).orElse(null);
            if (winner == null) {
                entry.getValue().forEach(l -> skipped.add("#" + l.auctionId() + ": vencedor não existe mais"));
                continue;
            }
            long memberTotal = 0;
            var lots = new ArrayList<Map<String, Object>>();
            for (var lot : entry.getValue()) {
                refundOne(winner, lot);
                memberTotal += lot.charged();
                lots.add(Map.of(
                        "auctionId", lot.auctionId(),
                        "items", lot.items(),
                        "amount", lot.charged(),
                        "wonAt", lot.wonAt().toString()));
            }
            var first = entry.getValue().get(0);
            var payload = new LinkedHashMap<String, Object>();
            payload.put("total", memberTotal);
            payload.put("cancelledBy", first.deletedBy());
            if (first.deletedByDiscordId() != null) payload.put("cancelledByDiscordId", first.deletedByDiscordId());
            payload.put("lots", lots);
            noticeService.create(winner.getId(), MemberNoticeService.AUCTION_REFUND, payload);

            long memberId = winner.getId();
            webSocketPublisher.publishPointsUpdate(memberId, () -> Map.of(
                    "memberId", memberId,
                    "availablePoints", pointsService.getAvailablePoints(memberId)));
            auctions += entry.getValue().size();
            total += memberTotal;
            members++;
            log.info("Reembolso de leilão: {} recebeu {} pts de {} leilão(ões)", winner.getNickname(), memberTotal,
                    entry.getValue().size());
        }
        return new Result(auctions, members, total, skipped);
    }

    private void refundOne(Member winner, DeletedLot lot) {
        var actor = memberRepository.getReferenceById(lot.deletedById());
        // "leilão" no motivo: a Reversão aparece também em "Pontos de Leilão" no perfil.
        String reason = "Reembolso do leilão #" + lot.auctionId() + " (" + lot.items() + "), cancelado por "
                + lot.deletedBy();
        pointsService.adjustPoints(winner, actor, lot.charged(), PointsModality.REVERSAO, reason);
        auditLogService.log(AuditLogType.POINTS_ADJUSTED, actor, winner, Map.of(
                "amount", lot.charged(),
                "modality", PointsModality.REVERSAO.name(),
                "reason", reason,
                "refundAuctionId", lot.auctionId()));
    }

    private DeletedLot load(long auctionId, List<String> skipped) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM auction WHERE id = ?)",
                Boolean.class, auctionId))) {
            skipped.add("#" + auctionId + ": o leilão não foi excluído");
            return null;
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM audit_log WHERE type = 'POINTS_ADJUSTED'
                              AND payload->>'refundAuctionId' = ?)""", Boolean.class, String.valueOf(auctionId)))) {
            skipped.add("#" + auctionId + ": já foi reembolsado");
            return null;
        }
        var deleted = jdbc.query("""
                SELECT a.payload->>'items' AS items, a.payload->>'winnerId' AS winner_id, a.actor_id,
                       m.nickname, m.discord_id
                FROM audit_log a JOIN member m ON m.id = a.actor_id
                WHERE a.type = 'AUCTION_DELETED' AND a.payload->>'auctionId' = ?
                ORDER BY a.created_at DESC LIMIT 1
                """, (rs, i) -> new Object[] { rs.getString("items"), rs.getString("winner_id"), rs.getLong("actor_id"),
                        rs.getString("nickname"), rs.getString("discord_id") }, String.valueOf(auctionId));
        if (deleted.isEmpty()) {
            skipped.add("#" + auctionId + ": sem log de exclusão");
            return null;
        }
        var d = deleted.get(0);
        String winnerId = (String) d[1];
        if (winnerId == null || !winnerId.matches("\\d+")) {
            skipped.add("#" + auctionId + ": sem vencedor");
            return null;
        }
        var closed = jdbc.query("""
                SELECT COALESCE(payload->>'charged', payload->>'amount') AS charged, created_at
                FROM audit_log WHERE type = 'AUCTION_CLOSED' AND payload->>'auctionId' = ?
                ORDER BY created_at DESC LIMIT 1
                """, (rs, i) -> new Object[] { rs.getString("charged"), rs.getTimestamp("created_at").toInstant() },
                String.valueOf(auctionId));
        if (closed.isEmpty() || closed.get(0)[0] == null) {
            skipped.add("#" + auctionId + ": sem log de encerramento com a cobrança");
            return null;
        }
        long charged = Long.parseLong((String) closed.get(0)[0]);
        if (charged <= 0) {
            skipped.add("#" + auctionId + ": nada foi cobrado");
            return null;
        }
        return new DeletedLot(auctionId, (String) d[0], Long.parseLong(winnerId), charged, (Instant) closed.get(0)[1],
                (Long) d[2], (String) d[3], (String) d[4]);
    }
}
