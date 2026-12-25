package com.guild.app.pvp.controller;

import com.guild.app.pvp.service.PvpService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * PvP dos membros, só para a DLL (sem login, liberado no SecurityConfig), pelo nome do personagem de membro aprovado.
 * POST: uma kill ou morte do próprio personagem por linha; responde quantas viraram linha nova.
 * GET: a janela do jogo (rankings e histórico) do período; formato em {@link PvpService#board}.
 */
@RestController
@RequestMapping("/api/pvp/game")
@RequiredArgsConstructor
public class PvpController {
    private final PvpService service;

    @PostMapping(produces = "text/plain;charset=UTF-8")
    public String report(@RequestParam(required = false) String character, @RequestBody(required = false) String body) {
        return Integer.toString(service.ingest(character, body));
    }

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String board(@RequestParam(required = false) String character,
                        @RequestParam(defaultValue = "today") String period) {
        return service.board(character, period);
    }

    /** Killfeed: as kills do último minuto; a DLL pede quando a versão no cabeçalho do shout muda. */
    @GetMapping(value = "/feed", produces = "text/plain;charset=UTF-8")
    public String feed(@RequestParam(required = false) String character) {
        return service.feed(character);
    }
}
