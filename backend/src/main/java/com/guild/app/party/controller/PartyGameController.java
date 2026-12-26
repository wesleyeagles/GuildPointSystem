package com.guild.app.party.controller;

import com.guild.app.common.exception.AppException;
import com.guild.app.party.service.PartyGameService;
import com.guild.app.shout.service.GameLanguage;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

/**
 * Caminho fora de /api/parties: "/game/kick" cairia em "/{id}/kick" do site.
 * Janela PARTY da DLL 2.10.0 (sem login, liberado no SecurityConfig), pelo nome do personagem. Respostas em text/plain
 * UTF-8; o formato está em {@link PartyGameService}. Erro = status e o texto, no idioma do personagem.
 */
@RestController
@RequestMapping("/api/party-game")
@RequiredArgsConstructor
public class PartyGameController {
    private static final MediaType TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private final PartyGameService service;
    private final GameLanguage language;

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> board(@RequestParam(required = false) String character) {
        return text(character, () -> service.board(character));
    }

    /** Pedidos e convites para o card; 204 = nenhum. */
    @GetMapping(value = "/cards", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> cards(@RequestParam(required = false) String character) {
        return text(character, () -> service.cards(character));
    }

    /** Uma ação; 200 = o quadro novo inteiro. O local da PT ("create", "create-empty") vai no corpo; "target" = quem entra na PT ("fill", "move"); o corpo de "enqueue" é o nick. */
    @PostMapping(value = "/{action}", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> act(@PathVariable String action, @RequestParam(required = false) String character,
                                      @RequestParam(required = false) Long id, @RequestParam(required = false) Long target,
                                      @RequestParam(required = false) String kind,
                                      @RequestParam(required = false) String map, @RequestBody(required = false) String spot) {
        return text(character, () -> service.act(character, action, id, target, kind, map, spot));
    }

    private ResponseEntity<String> text(String character, Supplier<String> body) {
        try {
            String answer = body.get();
            return answer.isEmpty() ? ResponseEntity.noContent().build() : ResponseEntity.ok().contentType(TEXT).body(answer);
        } catch (AppException e) {
            return ResponseEntity.status(e.getStatus()).contentType(TEXT).body(language.text(character, e.getMessage()));
        }
    }
}
