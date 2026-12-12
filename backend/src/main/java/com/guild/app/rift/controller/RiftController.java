package com.guild.app.rift.controller;

import com.guild.app.rift.service.RiftService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * Rifts no mapa do jogo. POST /game é da DLL (sem login, liberado no SecurityConfig): manda os avisos que viu no chat
 * (corpo pode ser vazio) e recebe os rifts ativos. Formato no {@link RiftService}.
 */
@RestController
@RequestMapping("/api/rifts")
@RequiredArgsConstructor
public class RiftController {
    private final RiftService service;

    @PostMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public String game(@RequestParam(required = false) String character, @RequestBody(required = false) String body) {
        return service.game(character, body);
    }
}
