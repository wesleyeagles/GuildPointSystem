package com.guild.app.pbstatus;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** Status dos PBs (kbase) para o painel da DLL; sem login, liberado no SecurityConfig. Formato em {@link PbStatusService#forGame}. */
@RestController
@RequestMapping("/api/pb-status/game")
@RequiredArgsConstructor
public class PbStatusController {

    private final PbStatusService service;

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String status(@RequestParam(required = false) String character, @RequestParam(required = false) Long since) {
        return service.forGame(character, since);
    }

    /** Pagina da kbase lida pela DLL que o site escolheu (cabecalho X-Cerberus-Kbase): 204 = usada, 409 = nao. */
    @PostMapping(value = "/page", consumes = "text/plain")
    public org.springframework.http.ResponseEntity<Void> page(@RequestParam(required = false) String character,
                                                              @RequestBody(required = false) String html) {
        return service.acceptRelay(character, html) ? org.springframework.http.ResponseEntity.noContent().build()
            : org.springframework.http.ResponseEntity.status(409).build();
    }
}
