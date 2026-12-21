package com.guild.app.marquee;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Tarja no jogo pela DLL (sem login, liberado no SecurityConfig), pelo nome do personagem, como o shout.
 * GET: a tarja ("versão, tocando, posição, altura, fonte, velocidade, fundo, opacidade, cor, autor, texto" separados
 * por TAB); 204 = nenhuma. PUT (Líder/Administrador): grava, text/plain UTF-8. DELETE: remove de todos.
 */
@RestController
@RequestMapping("/api/marquee/game")
@RequiredArgsConstructor
public class MarqueeController {
    private final MarqueeService service;

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> current(@RequestParam(required = false) String character) {
        return service.forGame(character).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** 204 = gravada; 403 sem permissão, 400 inválida. */
    @PutMapping(consumes = "text/plain")
    public ResponseEntity<Void> save(@RequestParam(required = false) String character,
                                     @RequestBody(required = false) String body) {
        service.save(character, body);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> remove(@RequestParam(required = false) String character) {
        service.remove(character);
        return ResponseEntity.noContent().build();
    }
}
