package com.guild.app.partyclass;

import com.guild.app.common.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

/** Classe dos integrantes da PT para a DLL (sem login, liberado no SecurityConfig), pelo nome do personagem. */
@RestController
@RequestMapping("/api/party-class/game")
@RequiredArgsConstructor
public class PartyClassGameController {

    private static final MediaType TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private final PartyClassService service;

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> classes(@RequestParam(required = false) String character,
                                          @RequestParam(required = false) String nicks) {
        try {
            return ResponseEntity.ok().contentType(TEXT).body(service.classes(character, nicks));
        } catch (AppException e) {
            return ResponseEntity.status(e.getStatus()).contentType(TEXT).body(e.getMessage());
        }
    }
}
