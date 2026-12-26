package com.guild.app.worngear;

import com.guild.app.common.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

/** Pecas vestidas, para a DLL (sem login, liberado no SecurityConfig), pelo nome do personagem. */
@RestController
@RequestMapping("/api/worn-gear/game")
@RequiredArgsConstructor
public class WornGearController {
    private static final MediaType TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private final WornGearService service;

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> get(@RequestParam(required = false) String character,
                                      @RequestParam(required = false) String nick) {
        try {
            return ResponseEntity.ok().contentType(TEXT).body(service.get(character, nick));
        } catch (AppException e) {
            return ResponseEntity.status(e.getStatus()).contentType(TEXT).body(e.getMessage());
        }
    }

    @PostMapping(produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> save(@RequestParam(required = false) String character,
                                       @RequestBody(required = false) String body) {
        try {
            service.save(character, body);
            return ResponseEntity.ok().contentType(TEXT).body("");
        } catch (AppException e) {
            return ResponseEntity.status(e.getStatus()).contentType(TEXT).body(e.getMessage());
        }
    }
}
