package com.guild.app.ally.controller;

import com.guild.app.ally.service.BossHpService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** Vida dos PBs em tempo real (DLL; sem login, liberado no SecurityConfig). Formato em {@link BossHpService}. */
@RestController
@RequestMapping("/api/pb-live/game")
@RequiredArgsConstructor
public class BossHpController {
    private final BossHpService service;

    @PostMapping(produces = "text/plain;charset=UTF-8")
    public String report(@RequestParam(required = false) String character, @RequestBody(required = false) String body) {
        return service.report(character, body);
    }

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String view(@RequestParam(required = false) String character, @RequestParam(required = false) Long since,
                       @RequestParam(required = false) Integer pins, @RequestParam(required = false) Integer v) {
        return service.forGame(character, since, pins != null && pins == 1, v == null ? 1 : v);
    }
}
