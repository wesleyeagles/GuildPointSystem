package com.guild.app.newyear;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.PointsModality;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.points.service.PointsService;
import com.guild.app.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Quests do evento de Ano Novo, contadas pela DLL 1.96.0: cada "Random Reward Box (lvl.N)" que entra nas bolsas (fora
 * da combinação com o Random Reward Box Replicator) é uma quest entregue, de nível N (nível de Toys). A contagem aparece
 * na página Ano Novo e na ampulheta; com {@code quest_points} &gt; 0 (Admin+), cada quest dá pontos do site, até
 * {@code daily_cap} por dia (0 = sem limite). Dia = data de Brasília.
 */
@Service
@RequiredArgsConstructor
public class NewYearQuestService {
    static final ZoneId BRT = ZoneId.of("America/Sao_Paulo");
    /** Por linha e por envio: a DLL manda o que entrou em ~4 s; mais que isso não é entrega de quest. */
    static final int MAX_PER_LINE = 3, MAX_LINES = 5;
    public static final int MAX_POINTS = 100, MAX_CAP = 10_000;

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final PointsService pointsService;
    private final AuditLogService audit;
    private final WebSocketPublisher ws;
    Clock clock = Clock.systemUTC();

    public record Config(int questPoints, int dailyCap, String updatedBy) {}
    public record Today(int count, int points) {}
    public record MemberCount(String nickname, int count, int points) {}
    public record Stats(Today mine, List<MemberCount> today, List<MemberCount> event, Config config, boolean canConfigure) {}

    LocalDate day() { return LocalDate.now(clock.withZone(BRT)); }

    static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.isProfileComplete() && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }

    public Optional<Member> member(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        return members.findByGameCharacter(character.strip()).stream().filter(NewYearQuestService::eligible).findFirst();
    }

    public Config config() {
        return jdbc.queryForObject("SELECT quest_points,daily_cap,updated_by FROM new_year_config WHERE id=1",
                (r, n) -> new Config(r.getInt(1), r.getInt(2), r.getString(3)));
    }

    /** Envio da DLL: linhas {@code Q nível quantidade}. Devolve quantas quests contou. */
    @Transactional
    public int record(String character, String body) {
        Member found = member(character).orElseThrow(() -> new AppException("Personagem sem conta aprovada no site.", HttpStatus.FORBIDDEN));
        String[] lines = body == null ? new String[0] : body.replace("\r", "").split("\n");
        if (lines.length > MAX_LINES) throw new AppException("Linhas demais.", HttpStatus.BAD_REQUEST);
        Member member = members.findByIdForUpdate(found.getId()).orElseThrow();
        Date day = Date.valueOf(day());
        Config config = config();
        int counted = 0, award = 0;
        int pointsToday = today(member).points();
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length != 3 || !f[0].equals("Q")) continue;
            int level, n;
            try { level = Integer.parseInt(f[1]); n = Integer.parseInt(f[2]); } catch (NumberFormatException e) { continue; }
            if (level < 1 || level > 5 || n < 1) continue;
            n = Math.min(n, MAX_PER_LINE);
            int points = config.questPoints() * n;
            if (config.dailyCap() > 0) points = Math.max(0, Math.min(points, config.dailyCap() - pointsToday - award));
            jdbc.update("""
                INSERT INTO new_year_quest(member_id,day,level,count,points) VALUES(?,?,?,?,?)
                ON CONFLICT (member_id,day,level) DO UPDATE SET count=new_year_quest.count+EXCLUDED.count,
                    points=new_year_quest.points+EXCLUDED.points""", member.getId(), day, level, n, points);
            counted += n;
            award += points;
        }
        if (award > 0) {
            String reason = "Quests do evento de Ano Novo (" + counted + ")";
            pointsService.adjustPoints(member, member, award, PointsModality.EVENTO, reason);
            audit.log(AuditLogType.POINTS_ADJUSTED, member, member, Map.of(
                    "amount", award, "modality", PointsModality.EVENTO.name(), "reason", reason, "source", "NEW_YEAR"));
            Long id = member.getId();
            ws.publishPointsUpdate(id, () -> Map.of("memberId", id, "availablePoints", pointsService.getAvailablePoints(id)));
        }
        return counted;
    }

    public Today today(Member member) {
        return jdbc.queryForObject("SELECT coalesce(sum(count),0), coalesce(sum(points),0) FROM new_year_quest WHERE member_id=? AND day=?",
                (r, n) -> new Today(r.getInt(1), r.getInt(2)), member.getId(), Date.valueOf(day()));
    }

    public Stats stats(Member viewer) {
        String select = "SELECT m.nickname, sum(q.count), sum(q.points) FROM new_year_quest q JOIN member m ON m.id=q.member_id ";
        String tail = " GROUP BY m.nickname ORDER BY 2 DESC, 1 LIMIT 50";
        var row = (org.springframework.jdbc.core.RowMapper<MemberCount>) (r, n) -> new MemberCount(r.getString(1), r.getInt(2), r.getInt(3));
        List<MemberCount> today = jdbc.query(select + "WHERE q.day=?" + tail, row, Date.valueOf(day()));
        List<MemberCount> event = jdbc.query(select + tail, row);
        boolean admin = viewer.getRole().isAtLeast(Role.ADMINISTRADOR);
        return new Stats(today(viewer), today, event, config(), admin);
    }

    @Transactional
    public Config update(Member actor, int questPoints, int dailyCap) {
        if (!actor.getRole().isAtLeast(Role.ADMINISTRADOR)) throw new AppException("Você não tem permissão para esta ação.", HttpStatus.FORBIDDEN);
        if (questPoints < 0 || questPoints > MAX_POINTS) throw new AppException("Pontos por quest: de 0 a " + MAX_POINTS + ".", HttpStatus.BAD_REQUEST);
        if (dailyCap < 0 || dailyCap > MAX_CAP) throw new AppException("Limite por dia: de 0 a " + MAX_CAP + ".", HttpStatus.BAD_REQUEST);
        jdbc.update("UPDATE new_year_config SET quest_points=?, daily_cap=?, updated_by=?, updated_at=now() WHERE id=1",
                questPoints, dailyCap, actor.getNickname());
        audit.log(AuditLogType.NEW_YEAR_CONFIG_UPDATED, actor, actor, Map.of("questPoints", questPoints, "dailyCap", dailyCap));
        return config();
    }
}
