package com.guild.app.autoammo;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Quem pode usar a munição automática, montado pelo Líder dentro do jogo (sem login, liberado no SecurityConfig;
 * pelo nome do personagem, como o shout). 404 para qualquer outro personagem.
 */
@RestController
@RequestMapping("/api/auto-ammo/game/members")
@RequiredArgsConstructor
public class AutoAmmoController {
    private final AutoAmmoService service;

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String members(@RequestParam(required = false) String character) { return service.memberLines(character); }

    /** 204 = gravado; 404 = não é o Líder; 410 = o membro saiu da guild. */
    @PostMapping("/{memberId}")
    public ResponseEntity<Void> set(@PathVariable long memberId, @RequestParam boolean allowed,
                                    @RequestParam(required = false) String character) {
        service.set(character, memberId, allowed);
        return ResponseEntity.noContent().build();
    }
}
