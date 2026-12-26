package com.guild.app.autoammo;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Munição automática da DLL (2.9.2+), escondida: só o Líder e quem ele liberar veem a aba MUNIÇÃO e usam a troca.
 * O Líder escolhe os membros dentro do jogo. Para os outros nada indica que existe: a DLL não recebe
 * {@link #HEADER}, os endpoints respondem 404 e as mudanças ficam gravadas sem aparecer na aba Logs.
 */
@Service
@RequiredArgsConstructor
public class AutoAmmoService {
    /** No /api/shout/game/sender: "2" = Líder (usa e libera), "1" = liberado; ausente = nem mostra. */
    public static final String HEADER = "X-Cerberus-Ammo";

    public enum Access { NONE, ALLOWED, LEADER }

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final AuditLogService audit;

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }

    private List<Member> accounts(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return List.of();
        return members.findByGameCharacter(character.strip()).stream().filter(AutoAmmoService::eligible).toList();
    }

    @Transactional(readOnly = true)
    public Access access(String character) {
        List<Member> accounts = accounts(character);
        if (accounts.stream().anyMatch(m -> m.getRole() == Role.LIDER)) return Access.LEADER;
        for (Member m : accounts)
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM auto_ammo_user WHERE member_id=?)", Boolean.class, m.getId())))
                return Access.ALLOWED;
        return Access.NONE;
    }

    /** Valor de {@link #HEADER}; vazio = não mandar. */
    public Optional<String> header(String character) {
        return switch (access(character)) {
            case LEADER -> Optional.of("2");
            case ALLOWED -> Optional.of("1");
            case NONE -> Optional.empty();
        };
    }

    private Member leader(String character) {
        return accounts(character).stream().filter(m -> m.getRole() == Role.LIDER).findFirst()
            .orElseThrow(() -> new AppException("Não encontrado", HttpStatus.NOT_FOUND));
    }

    /** Membros que o Líder pode liberar: "id TAB 1 se liberado, senão 0 TAB nick" por linha (sem o próprio Líder). */
    @Transactional(readOnly = true)
    public String memberLines(String character) {
        leader(character);
        Set<Long> allowed = new HashSet<>(jdbc.queryForList("SELECT member_id FROM auto_ammo_user", Long.class));
        StringBuilder out = new StringBuilder();
        members.findByStatusOrderByPointsDesc(MemberStatus.APROVADO).stream()
            .filter(m -> eligible(m) && m.getRole() != Role.LIDER)
            .sorted(Comparator.comparing(Member::getNickname, String.CASE_INSENSITIVE_ORDER))
            .forEach(m -> out.append(m.getId()).append('\t').append(allowed.contains(m.getId()) ? 1 : 0).append('\t')
                .append(m.getNickname().replaceAll("[\\p{Cntrl}]", " ")).append('\n'));
        return out.toString();
    }

    /** Líder: libera ou tira um membro. Repetir o mesmo pedido não muda nada. */
    @Transactional
    public void set(String character, long memberId, boolean allowed) {
        Member me = leader(character);
        Member target = members.findById(memberId).filter(m -> !allowed || eligible(m))
            .orElseThrow(() -> new AppException("Membro não encontrado", HttpStatus.GONE));
        int changed = allowed
            ? jdbc.update("INSERT INTO auto_ammo_user(member_id,added_by) VALUES(?,?) ON CONFLICT DO NOTHING", memberId, me.getId())
            : jdbc.update("DELETE FROM auto_ammo_user WHERE member_id=?", memberId);
        if (changed > 0) audit.log(AuditLogType.AUTO_AMMO_ACCESS_UPDATED, me, target, Map.of("allowed", allowed));
    }
}
