package com.guild.app.auction.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Reembolso pela variável de ambiente AUCTION_REFUND_IDS (ex.: "280-290" ou "281,288"), feito quando o backend
 * sobe. Pode ficar definida: leilão já reembolsado é pulado.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuctionRefundStartup {

    private final AuctionRefundService refundService;

    @Value("${AUCTION_REFUND_IDS:}")
    private String ids;

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        if (ids == null || ids.isBlank()) return;
        try {
            var result = refundService.refundDeleted(parse(ids));
            log.info("AUCTION_REFUND_IDS={}: {} leilões, {} membros, {} pts; pulados: {}", ids,
                    result.refundedAuctions(), result.members(), result.totalPoints(), result.skipped());
        } catch (Exception e) {
            log.error("AUCTION_REFUND_IDS={}: reembolso falhou", ids, e);
        }
    }

    static List<Long> parse(String spec) {
        var out = new ArrayList<Long>();
        for (String part : spec.split(",")) {
            String p = part.strip();
            if (p.isEmpty()) continue;
            int dash = p.indexOf('-');
            if (dash > 0) {
                long from = Long.parseLong(p.substring(0, dash).strip());
                long to = Long.parseLong(p.substring(dash + 1).strip());
                for (long i = from; i <= to; i++) out.add(i);
            } else {
                out.add(Long.parseLong(p));
            }
        }
        return out;
    }
}
