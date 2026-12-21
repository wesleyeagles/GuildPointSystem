package com.guild.app.auction.controller;

import com.guild.app.auction.service.AuctionRefundService;
import com.guild.app.common.enums.Role;
import com.guild.app.common.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Admin: devolve os pontos dos vencedores de leilões que foram excluídos. */
@RestController
@RequestMapping("/api/auctions/refund-deleted")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class AuctionRefundController {
    private final AuctionRefundService service;

    public record Request(List<Long> auctionIds) {}

    @PostMapping
    public AuctionRefundService.Result refund(@RequestBody Request body) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        return service.refundDeleted(body.auctionIds() == null ? List.of() : body.auctionIds());
    }
}
