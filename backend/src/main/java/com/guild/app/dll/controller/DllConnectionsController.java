package com.guild.app.dll.controller;

import com.guild.app.dll.dto.DllConnectionsView;
import com.guild.app.dll.service.DllConnectionsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class DllConnectionsController {
    private final DllConnectionsService service;

    @GetMapping("/api/dll/connections")
    public ResponseEntity<DllConnectionsView> connections() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.snapshot());
    }
}
