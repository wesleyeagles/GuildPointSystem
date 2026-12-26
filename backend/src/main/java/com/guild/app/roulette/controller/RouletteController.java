package com.guild.app.roulette.controller;

import com.guild.app.roulette.service.RouletteService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Roleta no jogo, toda pela DLL (sem login, liberado no SecurityConfig), pelo nome do personagem, como o shout: o
 * Líder/Administrador monta e gira nas Configurações do jogo; quem foi escolhido vê no meio da tela.
 */
@RestController
@RequestMapping("/api/roulettes")
@RequiredArgsConstructor
public class RouletteController {
    private final RouletteService service;

    /** Roleta na tela agora (ver {@link RouletteService#format}); 204 = nenhuma para este personagem. */
    @GetMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> game(@RequestParam(required = false) String character) {
        return service.current(character)
            .map(r -> ResponseEntity.ok(RouletteService.format(r)))
            .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Membros para escolher ({@link RouletteService#memberLines}); 403 para quem não é Líder/Administrador. */
    @GetMapping(value = "/game/members", produces = "text/plain;charset=UTF-8")
    public String members(@RequestParam(required = false) String character) { return service.memberLines(character); }

    /** Sorteia e mostra ({@link RouletteService#parse}): 204; 403 sem permissão, 400 inválida, 404 membro, 409 já tem uma. */
    @PostMapping(value = "/game", consumes = "text/plain")
    public ResponseEntity<Void> create(@RequestParam(required = false) String character,
                                       @RequestBody(required = false) String body) {
        service.create(RouletteService.parse(body), character);
        return ResponseEntity.noContent().build();
    }
}
