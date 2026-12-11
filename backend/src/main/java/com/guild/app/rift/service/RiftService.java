package com.guild.app.rift.service;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rifts avisados no chat do jogo ("Notice : Mystic Rift (Caliana) will form in the Ether location in 10 minutes,
 * coordinates [X:38, Y:40]."). A DLL (1.70.1+) de quem vê o aviso manda o rift com o horário em que forma (relógio do
 * site); toda DLL pede a lista e desenha a bolinha no mapa, mesmo quem entrou no jogo depois do aviso.
 *
 * <p>Corpo do POST, uma linha por aviso (vazio = só pede a lista):
 * <ul>
 *   <li>{@code F TAB formsAtEpoch TAB gridX TAB gridY TAB local TAB nome} — vai formar</li>
 *   <li>{@code E TAB nome} — acabou (aviso de fim do servidor)</li>
 * </ul>
 * Resposta: os rifts ativos, {@code formsAt TAB expiresAt TAB gridX TAB gridY TAB local TAB nome} por linha.
 */
@Service
@RequiredArgsConstructor
public class RiftService {
    /** O rift fica aberto ~1 h depois de formar (Caliana, pb_schedule da DLL). */
    public static final long OPEN_SECONDS = 3600;
    /** O mesmo rift avisado por vários membros: formsAt até 5 min de diferença = o mesmo. */
    static final long SAME_SECONDS = 300;
    static final int MAX_LINES = 20, MAX_NAME = 80, MAX_LOCATION = 64;

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private Clock clock = Clock.systemUTC();

    /** Testes: relógio fixo. */
    public void useClock(Clock value) { clock = value; }

    public record Report(long formsAt, int gridX, int gridY, String location, String name) {}
    public record Parsed(List<Report> forms, List<String> ended) {}

    static boolean text(String s, int max) {
        return !s.isEmpty() && s.length() <= max && s.chars().allMatch(c -> c >= 0x20 && c < 0x7F && c != '\t');
    }

    /** Linhas que não fecham são puladas (as outras valem). */
    static Parsed parse(String body, long now) {
        List<Report> forms = new ArrayList<>();
        List<String> ended = new ArrayList<>();
        if (body == null || body.isBlank()) return new Parsed(forms, ended);
        int count = 0;
        for (String raw : body.split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || ++count > MAX_LINES) continue;
            String[] f = line.split("\t", -1);
            if (f.length == 2 && f[0].equals("E")) {
                String name = f[1].strip();
                if (text(name, MAX_NAME)) ended.add(name);
                continue;
            }
            if (f.length != 6 || !f[0].equals("F")) continue;
            long formsAt;
            int x, y;
            try {
                formsAt = Long.parseLong(f[1]);
                x = Integer.parseInt(f[2]);
                y = Integer.parseInt(f[3]);
            } catch (NumberFormatException e) {
                continue;
            }
            String location = f[4].strip(), name = f[5].strip();
            if (x < 3 || y < 3 || x > 400 || y > 400) continue;
            if (formsAt < now - OPEN_SECONDS || formsAt > now + 11 * 3600) continue;
            if (!text(location, MAX_LOCATION) || !text(name, MAX_NAME) || !name.contains("Rift")) continue;
            forms.add(new Report(formsAt, x, y, location, name));
        }
        return new Parsed(forms, ended);
    }

    private Optional<Member> member(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        return members.findByGameCharacter(character.strip()).stream()
            .filter(m -> m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null)
            .findFirst();
    }

    /** Guarda o que a DLL de {@code character} viu e devolve os rifts ativos; 403 se não é de membro aprovado. */
    @Transactional
    public String game(String character, String body) {
        Member member = member(character)
            .orElseThrow(() -> new AppException("Personagem sem conta aprovada.", HttpStatus.FORBIDDEN));
        Instant now = clock.instant();
        Timestamp nowTs = Timestamp.from(now);
        Parsed parsed = parse(body, now.getEpochSecond());
        for (String name : parsed.ended())
            jdbc.update("UPDATE rift_notice SET ended_at=? WHERE ended_at IS NULL AND expires_at>? AND forms_at<=? AND name=?",
                nowTs, nowTs, nowTs, name);
        for (Report r : parsed.forms()) {
            Timestamp forms = Timestamp.from(Instant.ofEpochSecond(r.formsAt()));
            Timestamp expires = Timestamp.from(Instant.ofEpochSecond(r.formsAt() + OPEN_SECONDS));
            List<Long> same = jdbc.queryForList("""
                SELECT id FROM rift_notice WHERE ended_at IS NULL AND name=? AND lower(location)=lower(?)
                  AND abs(extract(epoch FROM forms_at) - ?) <= ?""", Long.class,
                r.name(), r.location(), r.formsAt(), SAME_SECONDS);
            if (!same.isEmpty()) continue;
            // Aviso novo do mesmo rift (outra abertura): o anterior acaba.
            jdbc.update("UPDATE rift_notice SET ended_at=? WHERE ended_at IS NULL AND name=? AND lower(location)=lower(?)",
                nowTs, r.name(), r.location());
            jdbc.update("""
                INSERT INTO rift_notice(name,location,grid_x,grid_y,forms_at,expires_at,reported_by,created_at)
                VALUES(?,?,?,?,?,?,?,?)""",
                r.name(), r.location(), r.gridX(), r.gridY(), forms, expires, member.getId(), nowTs);
        }
        StringBuilder out = new StringBuilder();
        jdbc.query("""
            SELECT forms_at,expires_at,grid_x,grid_y,location,name FROM rift_notice
            WHERE ended_at IS NULL AND expires_at>? ORDER BY forms_at, id LIMIT 8""",
            rs -> {
                out.append(rs.getTimestamp(1).toInstant().getEpochSecond()).append('\t')
                   .append(rs.getTimestamp(2).toInstant().getEpochSecond()).append('\t')
                   .append(rs.getInt(3)).append('\t').append(rs.getInt(4)).append('\t')
                   .append(rs.getString(5)).append('\t').append(rs.getString(6)).append('\n');
            }, nowTs);
        return out.toString();
    }
}
