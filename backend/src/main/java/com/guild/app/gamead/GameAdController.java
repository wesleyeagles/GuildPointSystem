package com.guild.app.gamead;

import com.guild.app.common.exception.AppException;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.gamead.GameAdService.View;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;

/**
 * AD no jogo. Site (Admin/Líder): lista, sobe MP4, toca e apaga. DLL (sem login, liberado no SecurityConfig): o que
 * está tocando e o arquivo.
 */
@RestController
@RequestMapping("/api/ads")
@RequiredArgsConstructor
public class GameAdController {
    private final GameAdService service;

    /** "versão TAB id TAB bytes TAB sha256"; 204 = nada tocando para este personagem. */
    @GetMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> game(@RequestParam(required = false) String character) {
        return service.forGame(character).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** O MP4 (a DLL confere tamanho e sha256 antes de tocar). */
    @GetMapping("/game/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable long id) {
        return service.file(id)
            .map(data -> ResponseEntity.ok().contentType(MediaType.parseMediaType("video/mp4"))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1))).body(data))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public View view() { return service.view(SecurityUtils.currentMember()); }

    @PreAuthorize("isAuthenticated()")
    @PostMapping
    public View upload(@RequestParam("file") MultipartFile file,
                       @RequestParam(value = "name", required = false) String name) throws IOException {
        String shown = name != null && !name.isBlank() ? name : file.getOriginalFilename();
        if (file.getSize() > GameAdService.MAX_BYTES)
            throw new AppException("O vídeo pode ter no máximo " + GameAdService.MAX_BYTES / (1024 * 1024) + " MB.",
                HttpStatus.BAD_REQUEST);
        return service.upload(SecurityUtils.currentMember(), shown, file.getBytes());
    }

    /** Corpo {allMembers, memberIds}; sem corpo = todos os membros. */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/play")
    public View play(@PathVariable long id, @RequestBody(required = false) GameAdService.PlayRequest body) {
        return service.play(SecurityUtils.currentMember(), id, body);
    }

    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/{id}")
    public View delete(@PathVariable long id) { return service.delete(SecurityUtils.currentMember(), id); }
}
