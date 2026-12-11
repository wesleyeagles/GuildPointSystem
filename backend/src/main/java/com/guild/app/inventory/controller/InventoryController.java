package com.guild.app.inventory.controller;

import com.guild.app.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * Inventário do membro. POST /game é da DLL (sem login, liberado no SecurityConfig): a cópia inteira das 5 bolsas
 * pelo nome do personagem; responde quantas pilhas. GET /{memberId} é do perfil (Administrador+).
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {
    private final InventoryService service;

    @PostMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public String game(@RequestParam(required = false) String character, @RequestBody(required = false) String body) {
        return Integer.toString(service.ingest(character, body));
    }

    @GetMapping("/{memberId}")
    public InventoryService.Inventory get(@PathVariable long memberId) {
        return service.get(memberId);
    }
}
