package com.guild.app.points.dto;

import com.guild.app.common.enums.PointsModality;

import java.time.Instant;

/**
 * One auction movement in a member's points: the automatic charge when the member wins, a manual
 * adjustment with modality Leilão, or a refund of an auction charge.
 *
 * @param auctionId set only for the automatic charge ({@code null} for manual entries)
 * @param items     the lot's items, {@code null} when the auction was deleted or the entry is manual
 */
public record AuctionChargeResponse(
        Long id,
        long amount,
        PointsModality modality,
        String reason,
        Long auctionId,
        String items,
        String actorNickname,
        Instant createdAt
) {}
