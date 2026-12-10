package com.guild.app.chatgroup.controller;

import com.guild.app.chatgroup.service.ChatGroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * Grupos do Chat+ (DLL 1.68.0, sem login, liberado no SecurityConfig): POST /game?character=&amp;after= com os
 * comandos do jogador no corpo; devolve cursor, grupos, membros e mensagens. Ver {@link ChatGroupService}.
 */
@RestController
@RequestMapping("/api/chat-groups")
@RequiredArgsConstructor
public class ChatGroupController {
    private final ChatGroupService service;

    @PostMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public String game(@RequestParam(required = false) String character,
                       @RequestParam(defaultValue = "0") long after,
                       @RequestBody(required = false) String body) {
        return service.exchange(character, after, body);
    }
}
