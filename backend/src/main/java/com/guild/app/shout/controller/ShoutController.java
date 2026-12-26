package com.guild.app.shout.controller;

import com.guild.app.dll.service.DllReleaseService;
import com.guild.app.shout.service.GameLanguage;
import com.guild.app.shout.service.ShoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Shout no jogo, todo pela DLL (sem login, liberado no SecurityConfig), pelo nome do personagem.
 * Textos em UTF-8; a mensagem vai no corpo como text/plain.
 */
@RestController
@RequestMapping("/api/shout/game")
@RequiredArgsConstructor
public class ShoutController {

    /** Última versão da DLL publicada com atualização automática (lido pela DLL 1.33.0+, site_http.hpp). */
    public static final String LATEST_HEADER = "X-Cerberus-Latest";

    /** No /sender: "1" = personagem de Moderador, Administrador ou Líder (lido pela DLL 1.93.0+). */
    public static final String STAFF_HEADER = "X-Cerberus-Staff";

    private final ShoutService service;
    private final DllReleaseService dllReleases;
    private final GameLanguage language;
    private final com.guild.app.pbstatus.PbStatusService pbStatus;
    private final com.guild.app.marquee.MarqueeService marquee;
    private final com.guild.app.gamead.GameAdService gameAds;
    private final com.guild.app.newyear.NewYearService newYear;
    private final com.guild.app.pvp.service.PvpService pvp;
    private final com.guild.app.autoammo.AutoAmmoService autoAmmo;

    /**
     * "id&lt;TAB&gt;autor&lt;TAB&gt;mensagem"; 204 = nenhum shout ativo para este personagem. Toda DLL no mundo
     * pergunta a cada 5 s: a resposta leva também a última versão da DLL, para atualizar na hora, e o idioma
     * do personagem ({@link GameLanguage#HEADER}: "en" = tag "English Player", lido pela DLL 1.39.0+).
     */
    @GetMapping(produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> current(@RequestParam(required = false) String character) {
        HttpHeaders headers = new HttpHeaders();
        String latest = dllReleases.announcedVersion();
        if (!latest.isEmpty()) headers.set(LATEST_HEADER, latest);
        // Tarja no jogo: a DLL 1.91.0+ pede a tarja só quando esta versão muda (0 = nenhuma).
        headers.set(com.guild.app.marquee.MarqueeService.VERSION_HEADER, Long.toString(marquee.version()));
        // AD no jogo: a DLL 1.94.0+ pede o AD só quando esta versão muda (0 = nada tocando).
        headers.set(com.guild.app.gamead.GameAdService.VERSION_HEADER, Long.toString(gameAds.version()));
        // Killfeed: a DLL 2.1.0+ pede as kills recentes só quando esta versão muda.
        headers.set(com.guild.app.pvp.service.PvpService.VERSION_HEADER, Long.toString(pvp.version()));
        if (character != null && !character.isBlank()) headers.set(GameLanguage.HEADER, language.code(character));
        // Kbase dos PBs: este membro le a pagina do PC dele e manda (DLL 1.86.0+; as antigas ignoram).
        if (pbStatus.claimRelay(character, true)) headers.set(com.guild.app.pbstatus.PbStatusService.RELAY_HEADER, "1");
        // Evento de Ano Novo: este membro le uma pagina de cerberus-games.com/tree (DLL 1.96.0+; as antigas ignoram).
        newYear.claimRelay(character, service::isMember).ifPresent(code -> headers.set(com.guild.app.newyear.NewYearService.RELAY_HEADER, code));
        return service.forGame(character)
            .map(s -> ResponseEntity.ok().headers(headers).body(s.id() + "\t" + s.author() + "\t" + s.message() + "\n"))
            .orElseGet(() -> ResponseEntity.noContent().headers(headers).build());
    }

    /**
     * Se a DLL mostra o botão de shout: 204 = personagem de Líder/Administrador, 404 = não. {@link #STAFF_HEADER}
     * diz se é Moderador ou acima (a DLL 1.93.0 mostra a opção dos pontos inimigos no mapa).
     */
    @GetMapping("/sender")
    public ResponseEntity<Void> sender(@RequestParam(required = false) String character) {
        var response = service.sender(character).isPresent() ? ResponseEntity.noContent() : ResponseEntity.status(404);
        response.header(STAFF_HEADER, service.staff(character) ? "1" : "0");
        autoAmmo.header(character).ifPresent(value -> response.header(com.guild.app.autoammo.AutoAmmoService.HEADER, value));
        return response.build();
    }

    /** Envia o shout: 204 = enviado; 403 sem permissão, 400 mensagem inválida, 409 aguarde. */
    @PostMapping(consumes = "text/plain")
    public ResponseEntity<Void> send(@RequestParam(required = false) String character,
                                     @RequestBody(required = false) String message) {
        service.send(character, message);
        return ResponseEntity.noContent().build();
    }
}
