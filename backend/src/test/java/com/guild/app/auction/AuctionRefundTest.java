package com.guild.app.auction;

import com.guild.app.auction.service.AuctionRefundService;
import com.guild.app.notice.service.MemberNoticeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AuctionRefundTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired AuctionRefundService refunds;
    @Autowired MemberNoticeService notices;
    @Autowired jakarta.persistence.EntityManager em;

    long member(String nick, long points, String discordId) {
        return jdbc.queryForObject(
            "INSERT INTO member(nickname,role,status,profile_complete,points,discord_id) VALUES(?,'MEMBRO','APROVADO',true,?,?) RETURNING id",
            Long.class, nick + "-" + UUID.randomUUID().toString().substring(0, 8), points, discordId);
    }

    /** Leilão ganho, cobrado e excluído: só os logs sobram (como em produção). */
    long deletedLot(long id, long winner, long charged, long deletedBy, String items) {
        jdbc.update("INSERT INTO audit_log(type,actor_id,payload) VALUES('AUCTION_CLOSED',?,jsonb_build_object('auctionId',?::bigint,'winnerId',?::bigint,'amount',?::bigint,'charged',?::bigint))",
            deletedBy, id, winner, charged + 50, charged);
        jdbc.update("INSERT INTO audit_log(type,actor_id,payload) VALUES('AUCTION_DELETED',?,jsonb_build_object('auctionId',?::bigint,'status','CLOSED','items',?::text,'amount',?::bigint,'winnerId',?::bigint))",
            deletedBy, id, items, charged + 50, winner);
        return id;
    }

    @Test @SuppressWarnings("unchecked")
    void refundsChargedPointsOncePerAuctionWithOneNoticePerWinner() {
        long admin = member("meow", 0, "123456789");
        long dan = member("dan", 10, null);
        long eli = member("eli", 5, null);
        long base = 9_000_000 + (System.nanoTime() % 100_000) * 10;
        deletedLot(base, dan, 170, admin, "(2GR) Twizer Rex Relic");
        deletedLot(base + 1, dan, 270, admin, "(3GR) Builder Relic");
        deletedLot(base + 2, eli, 100, admin, "(2GR) RashVafer Luther Relic");
        jdbc.update("INSERT INTO audit_log(type,actor_id,payload) VALUES('AUCTION_DELETED',?,jsonb_build_object('auctionId',?::bigint,'status','CANCELLED','items','x','amount',0,'winnerId','none'))",
            admin, base + 3);

        var result = refunds.refundDeleted(List.of(base, base + 1, base + 2, base + 3, base + 4));
        em.flush();

        assertEquals(3, result.refundedAuctions());
        assertEquals(2, result.members());
        assertEquals(540, result.totalPoints());
        assertEquals(2, result.skipped().size());   // sem vencedor + sem log
        assertEquals(450L, jdbc.queryForObject("SELECT points FROM member WHERE id=?", Long.class, dan));
        assertEquals(105L, jdbc.queryForObject("SELECT points FROM member WHERE id=?", Long.class, eli));
        assertEquals(2L, jdbc.queryForObject(
            "SELECT count(*) FROM points_adjustment WHERE member_id=? AND modality='REVERSAO' AND actor_id=? AND reason ILIKE 'Reembolso do leilão #%'",
            Long.class, dan, admin));
        assertEquals(2L, jdbc.queryForObject(
            "SELECT count(*) FROM audit_log WHERE type='POINTS_ADJUSTED' AND target_id=? AND payload->>'refundAuctionId' IS NOT NULL",
            Long.class, dan));

        var danNotices = notices.unseen(dan);
        assertEquals(1, danNotices.size());
        var payload = danNotices.get(0).payload();
        assertEquals(MemberNoticeService.AUCTION_REFUND, danNotices.get(0).type());
        assertEquals(440, ((Number) payload.get("total")).intValue());
        assertTrue(((String) payload.get("cancelledBy")).startsWith("meow"));
        assertEquals("123456789", payload.get("cancelledByDiscordId"));
        var lots = (List<Map<String, Object>>) payload.get("lots");
        assertEquals(List.of("(2GR) Twizer Rex Relic", "(3GR) Builder Relic"), lots.stream().map(l -> l.get("items")).toList());

        // Rodar de novo não paga em dobro nem cria outro aviso.
        var again = refunds.refundDeleted(List.of(base, base + 1, base + 2));
        em.flush();
        assertEquals(0, again.refundedAuctions());
        assertEquals(450L, jdbc.queryForObject("SELECT points FROM member WHERE id=?", Long.class, dan));
        assertEquals(1, notices.unseen(dan).size());

        notices.markSeen(danNotices.get(0).id(), dan);
        assertTrue(notices.unseen(dan).isEmpty());
        assertThrows(Exception.class, () -> notices.markSeen(danNotices.get(0).id(), eli));
    }

    @Test
    void refusesAuctionsThatStillExist() {
        long admin = member("adm", 0, null);
        long lot = jdbc.queryForObject(
            "INSERT INTO auction(duration_minutes,status,created_by_id,ends_at,current_bid,winner_id) VALUES(15,'CLOSED',?,now(),10,?) RETURNING id",
            Long.class, admin, admin);
        deletedLot(lot, admin, 10, admin, "x");
        var result = refunds.refundDeleted(List.of(lot));
        assertEquals(0, result.refundedAuctions());
        assertTrue(result.skipped().get(0).contains("não foi excluído"));
    }
}
