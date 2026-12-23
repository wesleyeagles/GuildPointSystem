package com.guild.app.ally.controller;

import com.guild.app.ally.service.AllyLiveService;
import com.guild.app.ally.service.MapOverviewViewerService;
import com.guild.app.ally.service.MapOverviewViewerService.NewViewer;
import com.guild.app.ally.service.MapOverviewViewerService.Viewer;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class AllyController {
    private final AllyLiveService live;
    private final MapOverviewViewerService viewers;
    private final com.guild.app.pbstatus.PbStatusService pbStatus;
    private final com.guild.app.gamead.GameAdService gameAds;

    /** DLL dos aliados (allyinfo; público, pelo nome do personagem; liberado no SecurityConfig). */
    @PostMapping(value = "/api/ally/game/status", produces = "text/plain;charset=UTF-8")
    public org.springframework.http.ResponseEntity<String> gameStatus(@RequestParam(required = false) String character,
                                                                      @RequestBody(required = false) String body) {
        String reply = live.report(character, body);
        var response = org.springframework.http.ResponseEntity.ok();
        // Kbase dos PBs: este aliado le a pagina do PC dele e manda (allyinfo 1.2.0+; as antigas ignoram).
        if (pbStatus.claimRelay(character, false)) response.header(com.guild.app.pbstatus.PbStatusService.RELAY_HEADER, "1");
        // AD no jogo: a allyinfo 1.5.0+ pede o AD quando esta versão muda (só toca para os aliados da lista do Admin).
        response.header(com.guild.app.gamead.GameAdService.VERSION_HEADER, Long.toString(gameAds.version()));
        return response.body(reply);
    }

    /** Quem vê o Mapa Geral além de Líder/Admin (Admin+ edita). */
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/api/map-overview/viewers")
    public List<Viewer> viewers() { return viewers.list(); }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/api/map-overview/viewers")
    public List<Viewer> add(@RequestBody NewViewer body) { return viewers.add(body); }

    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/api/map-overview/viewers/{id}")
    public List<Viewer> remove(@PathVariable long id) { return viewers.remove(id); }
}
