package com.guild.app.grmap;

import com.guild.app.common.security.SecurityUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/private/gr-map")
@PreAuthorize("isAuthenticated()")
public class GrMapController {
    private final GrMapService service;
    public GrMapController(GrMapService service){this.service=service;}
    private <T> ResponseEntity<T> response(T body){
        return ResponseEntity.ok().header("Cache-Control","private, no-store")
            .header("Vary","Authorization, Cookie").header("X-Content-Type-Options","nosniff").body(body);
    }
    @GetMapping("/access") public ResponseEntity<?> access(){
        return response(Map.of("canView",service.allowed(SecurityUtils.currentMember().getId())));
    }
    @GetMapping("/current") public ResponseEntity<?> current(){return response(service.current(SecurityUtils.currentMember().getId()));}
    @GetMapping("/snapshots/{id}/{file}") public ResponseEntity<?> asset(@PathVariable String id,@PathVariable String file){
        return response(service.asset(SecurityUtils.currentMember().getId(),id,file));
    }
}
