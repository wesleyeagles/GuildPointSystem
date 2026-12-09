package com.guild.app.guildchat.controller;

import com.guild.app.guildchat.service.GuildChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * /guild unificado (DLL, sem login, liberado no SecurityConfig): POST /game?character=&amp;guild=&amp;after= com o que o
 * personagem escreveu no /guild ("falante TAB texto" por linha, pode vir vazio); devolve o cursor e as mensagens
 * das outras guilds da lista "Guilds aliadas". Ver {@link GuildChatService}.
 */
@RestController
@RequestMapping("/api/guild-chat")
@RequiredArgsConstructor
public class GuildChatController {
    private final GuildChatService service;

    @PostMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public String game(@RequestParam(required = false) String character,
                       @RequestParam(required = false) String guild,
                       @RequestParam(defaultValue = "0") long after,
                       @RequestBody(required = false) String body) {
        return service.exchange(character, guild, after, body);
    }

    /** Buddy &gt; Guild unificado: "nick TAB online TAB local" dos membros das outras guilds da lista. */
    @GetMapping(value = "/game/roster", produces = "text/plain;charset=UTF-8")
    public String roster(@RequestParam(required = false) String character, @RequestParam(required = false) String guild) {
        return service.roster(character, guild);
    }

    /** DLL 1.67.1+: manda a lista do Buddy &gt; Guild do próprio jogo no corpo (mesmo formato) e recebe a das outras. */
    @PostMapping(value = "/game/roster", produces = "text/plain;charset=UTF-8")
    public String rosterWithNative(@RequestParam(required = false) String character, @RequestParam(required = false) String guild,
                                   @RequestBody(required = false) String body) {
        return service.roster(character, guild, body);
    }
}
