package com.guild.app.pvp.controller;

import com.guild.app.pvp.service.PvpService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * PvP dos membros, só para a DLL (sem login, liberado no SecurityConfig), pelo nome do personagem de membro aprovado.
 * POST: uma kill ou morte do próprio personagem por linha; responde quantas viraram linha nova.
 * GET: a janela do jogo (rankings e histórico) do período; formato em {@link PvpService#board}.
 */
@RestController
@RequiredArgsConstructor
public class PvpController {
    private final PvpService service;

    @PostMapping(value = "/api/pvp/game", produces = "text/plain;charset=UTF-8")
    public String report(@RequestParam(required = false) String character, @RequestBody(required = false) String body) {
        return Integer.toString(service.ingest(character, body));
    }

    @GetMapping(value = "/api/pvp/game", produces = "text/plain;charset=UTF-8")
    public String board(@RequestParam(required = false) String character,
                        @RequestParam(defaultValue = "today") String period) {
        return service.board(character, period);
    }

    /** Killfeed: as kills do último minuto; a DLL pede quando a versão muda ({@link #version} ou o cabeçalho do shout). */
    @GetMapping(value = "/api/pvp/game/feed", produces = "text/plain;charset=UTF-8")
    public String feed(@RequestParam(required = false) String character) {
        return service.feed(character);
    }

    /**
     * Só a versão do killfeed, no cabeçalho: toda DLL pergunta a cada 1 s e busca a kill nova na hora. A DLL 2.2.2 a
     * 2.3.1 pergunta em /api/marker/game (a antiga seta de marcação): o 204 também tira a seta que estiver na tela.
     */
    @GetMapping({"/api/pvp/game/version", "/api/marker/game"})
    public ResponseEntity<Void> version() {
        return ResponseEntity.noContent().header(PvpService.VERSION_HEADER, Long.toString(service.version())).build();
    }
}
