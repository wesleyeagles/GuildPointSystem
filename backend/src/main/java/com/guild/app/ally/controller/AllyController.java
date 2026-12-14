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

    /** DLL dos aliados (allyinfo; público, pelo nome do personagem; liberado no SecurityConfig). */
    @PostMapping(value = "/api/ally/game/status", produces = "text/plain;charset=UTF-8")
    public String gameStatus(@RequestParam(required = false) String character,
                             @RequestBody(required = false) String body) {
        return live.report(character, body);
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
