package com.guild.app.notice.controller;

import com.guild.app.common.security.SecurityUtils;
import com.guild.app.notice.service.MemberNoticeService;
import com.guild.app.notice.service.MemberNoticeService.Notice;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Avisos do membro logado que esperam ele clicar em "Entendi". */
@RestController
@RequestMapping("/api/notices")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class MemberNoticeController {
    private final MemberNoticeService service;

    @GetMapping
    public List<Notice> unseen() {
        return service.unseen(SecurityUtils.currentMember().getId());
    }

    @PostMapping("/{id}/seen")
    public ResponseEntity<Void> seen(@PathVariable long id) {
        service.markSeen(id, SecurityUtils.currentMember().getId());
        return ResponseEntity.noContent().build();
    }
}
