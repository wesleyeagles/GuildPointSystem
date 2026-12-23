package com.guild.app.newyear;

import com.guild.app.common.exception.AppException;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * Evento de Ano Novo 2027. Site (membro logado): {@code GET /api/new-year}; Admin+: {@code PUT /api/new-year/config}.
 * DLL (sem login, liberado no SecurityConfig, pelo personagem): {@code GET /api/new-year/game} (seção da ampulheta),
 * {@code POST /api/new-year/game/page?p=} (página do /tree pedida no cabeçalho do shout) e
 * {@code POST /api/new-year/game/quest} (quests entregues).
 */
@RestController
@RequestMapping("/api/new-year")
@RequiredArgsConstructor
@Validated
public class NewYearController {
    private final NewYearService service;
    private final NewYearQuestService quests;
    private final MemberRepository members;

    public record ConfigRequest(@NotNull @Min(0) @Max(NewYearQuestService.MAX_POINTS) Integer questPoints,
                                @NotNull @Min(0) @Max(NewYearQuestService.MAX_CAP) Integer dailyCap) {}

    private Member current() {
        return members.findById(SecurityUtils.currentMember().getId())
                .orElseThrow(() -> new AppException("Membro não encontrado.", HttpStatus.NOT_FOUND));
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public NewYearService.Overview overview() {
        return service.overview(current());
    }

    @PreAuthorize("isAuthenticated()")
    @PutMapping("/config")
    public NewYearQuestService.Config config(@RequestBody @Validated ConfigRequest request) {
        return quests.update(current(), request.questPoints(), request.dailyCap());
    }

    /** Linhas "L tom esquerda direita"; 204 fora do evento; 403 personagem sem conta aprovada. */
    @GetMapping(value = "/game", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> game(@RequestParam(required = false) String character) {
        Member member = quests.member(character)
                .orElseThrow(() -> new AppException("Personagem sem conta aprovada no site.", HttpStatus.FORBIDDEN));
        return service.forGame(character, member).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** 204 = usada; 409 = não foi pedida a este personagem ou a página não serve. */
    @PostMapping(value = "/game/page", consumes = "text/plain")
    public ResponseEntity<Void> page(@RequestParam(required = false) String character, @RequestParam int p,
                                     @RequestBody(required = false) String html) {
        return service.acceptRelay(character, p, html) ? ResponseEntity.noContent().build() : ResponseEntity.status(409).build();
    }

    /** Linhas "Q nível quantidade"; responde quantas contou. */
    @PostMapping(value = "/game/quest", consumes = "text/plain", produces = "text/plain;charset=UTF-8")
    public String quest(@RequestParam(required = false) String character, @RequestBody(required = false) String body) {
        return Integer.toString(quests.record(character, body));
    }
}
