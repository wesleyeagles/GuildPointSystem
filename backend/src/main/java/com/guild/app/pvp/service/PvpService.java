package com.guild.app.pvp.service;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.cw.service.CwAttendanceService;
import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Kills e mortes dos nossos membros em PvP. Cada DLL manda só o que é do próprio personagem: "matei" (K) ou
 * "morri" (D). Morte para mob não vem.
 * <ul>
 *   <li>As duas pontas da mesma morte (e um envio repetido) viram uma linha: mesma vítima, mesmo matador, até
 *       {@link #MERGE} de diferença.</li>
 *   <li>Fogo amigo (os dois são membros, ou o outro é de guild aliada) só aparece no histórico.</li>
 *   <li>A mesma vítima de novo em menos de {@link #REPEAT} não soma outra kill; a morte sempre soma.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PvpService {
    public static final Duration MERGE = Duration.ofSeconds(10), REPEAT = Duration.ofMinutes(3);
    /** Envio atrasado (sem internet) mais velho que isso não entra. */
    public static final Duration MAX_AGE = Duration.ofMinutes(30);
    public static final int MAX_LINES = 40, MAX_ROWS = 100;
    private static final ZoneId BRT = ZoneId.of("America/Sao_Paulo");

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final EnemyRadarService radar;
    private Clock clock = Clock.systemUTC();

    /** Testes: relógio fixo. */
    public void useClock(Clock value) { clock = value; }

    /** {@code kill}: o personagem matou {@code other}; senão, morreu para {@code other} (null = desconhecido). */
    record Report(boolean kill, long ageSeconds, String other, String otherGuild, String ownGuild, String map) {}

    /** "K|D TAB segundos atrás TAB outro TAB guild do outro TAB minha guild TAB mapa"; vazio se a linha não presta. */
    static Optional<Report> parse(String line) {
        String[] f = line.replace("\r", "").split("\t", -1);
        if (f.length != 6 || !(f[0].equals("K") || f[0].equals("D")) || !f[1].matches("\\d{1,6}")) return Optional.empty();
        long age = Long.parseLong(f[1]);
        boolean kill = f[0].equals("K");
        if (age > MAX_AGE.toSeconds() || !name(f[2], 32) || !name(f[3], 16) || !name(f[4], 16) || !name(f[5], 64))
            return Optional.empty();
        if (kill && f[2].isBlank()) return Optional.empty();
        return Optional.of(new Report(kill, age, blank(f[2]), blank(f[3]), blank(f[4]), blank(f[5])));
    }

    private static boolean name(String s, int max) {
        return s.length() <= max && s.chars().noneMatch(Character::isISOControl);
    }
    private static String blank(String s) { return s.isBlank() ? null : s.strip(); }

    private Optional<Member> member(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        return members.findByGameCharacter(character.strip()).stream()
            .filter(m -> m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null).findFirst();
    }

    private Member reporter(String character) {
        return member(character).orElseThrow(() -> new AppException("Personagem sem conta aprovada.", HttpStatus.FORBIDDEN));
    }

    @Transactional
    public int ingest(String character, String body) {
        Member me = reporter(character);
        if (body == null || body.isBlank()) return 0;
        String own = character.strip();
        Instant now = clock.instant();
        int added = 0, lines = 0;
        for (String line : body.split("\n")) {
            if (++lines > MAX_LINES) break;
            Optional<Report> parsed = parse(line);
            if (parsed.isEmpty()) continue;
            Report r = parsed.get();
            if (own.equalsIgnoreCase(r.other())) continue;
            if (record(me, own, r, now.minusSeconds(r.ageSeconds()))) added++;
        }
        return added;
    }

    private boolean record(Member me, String own, Report r, Instant at) {
        Member other = member(r.other()).orElse(null);
        String killer = r.kill() ? own : r.other(), victim = r.kill() ? r.other() : own;
        String killerGuild = r.kill() ? r.ownGuild() : r.otherGuild(), victimGuild = r.kill() ? r.otherGuild() : r.ownGuild();
        Long killerId = r.kill() ? me.getId() : other == null ? null : other.getId();
        Long victimId = !r.kill() ? me.getId() : other == null ? null : other.getId();
        // As duas pontas chegam quase juntas: uma por vez por vítima.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext('pvp_kill'), hashtext(lower(?)))", rs -> {}, victim);
        Timestamp from = Timestamp.from(at.minus(MERGE)), to = Timestamp.from(at.plus(MERGE));
        record Same(long id, String killer) {}
        List<Same> same = jdbc.query("""
            SELECT id,killer_name FROM pvp_kill
            WHERE lower(victim_name)=lower(?) AND occurred_at BETWEEN ? AND ?
              AND (killer_name IS NULL OR ?::varchar IS NULL OR lower(killer_name)=lower(?::varchar))
            ORDER BY killer_name IS NULL, occurred_at DESC LIMIT 1""",
            (rs, n) -> new Same(rs.getLong(1), rs.getString(2)), victim, from, to, killer, killer);
        if (!same.isEmpty() && (same.get(0).killer() != null || killer == null)) return false;
        boolean friendly = killerId != null && victimId != null
            || r.otherGuild() != null && radar.allyNames().contains(r.otherGuild());
        boolean counts = killerId != null && !friendly && !Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM pvp_kill WHERE kill_counts AND killer_member_id=? AND lower(victim_name)=lower(?)
              AND occurred_at>? AND occurred_at<?)""", Boolean.class,
            killerId, victim, Timestamp.from(at.minus(REPEAT)), Timestamp.from(at.plus(REPEAT))));
        if (!same.isEmpty()) {
            // A vítima não soube quem matou; agora a outra ponta disse.
            jdbc.update("UPDATE pvp_kill SET killer_member_id=?,killer_name=?,killer_guild=?,friendly=?,kill_counts=? WHERE id=?",
                killerId, killer, killerGuild, friendly, counts, same.get(0).id());
            return false;
        }
        jdbc.update("""
            INSERT INTO pvp_kill(killer_member_id,killer_name,killer_guild,victim_member_id,victim_name,victim_guild,
                                 map_name,friendly,kill_counts,occurred_at) VALUES(?,?,?,?,?,?,?,?,?,?)""",
            killerId, killer, killerGuild, victimId, victim, victimGuild, r.map(), friendly, counts, Timestamp.from(at));
        return true;
    }

    private record Span(Instant from, Instant to) {}

    /** today = dia de Brasília; week/month = últimos 7/30 dias; cw = a última CW que começou (até o fim real dela). */
    private Span span(String period) {
        Instant now = clock.instant(), later = now.plus(Duration.ofMinutes(1));
        return switch (period) {
            case "week" -> new Span(now.minus(Duration.ofDays(7)), later);
            case "month" -> new Span(now.minus(Duration.ofDays(30)), later);
            case "cw" -> lastCw(now);
            case "today" -> new Span(LocalDate.now(clock.withZone(BRT)).atStartOfDay(BRT).toInstant(), later);
            default -> throw new AppException("Período inválido.", HttpStatus.BAD_REQUEST);
        };
    }

    private Span lastCw(Instant now) {
        CwAttendanceService.Slot last = null;
        LocalDate day = LocalDate.now(clock.withZone(BRT));
        for (LocalDate d : List.of(day.minusDays(1), day, day.plusDays(1)))
            for (CwAttendanceService.Window w : CwAttendanceService.WINDOWS) {
                var slot = new CwAttendanceService.Slot(d, w);
                if (!slot.startsAt().isAfter(now) && (last == null || slot.startsAt().isAfter(last.startsAt()))) last = slot;
            }
        if (last == null) return new Span(now, now);
        List<Timestamp> ended = jdbc.queryForList("SELECT ended_at FROM cw_session WHERE cw_date=? AND cw_slot=? AND ended_at IS NOT NULL",
            Timestamp.class, Date.valueOf(last.date()), last.window().slot());
        return new Span(last.startsAt(), ended.isEmpty() ? last.windowEndsAt() : ended.get(0).toInstant());
    }

    /**
     * Linhas separadas por TAB, já na ordem da janela:
     * "K nick kills mortes" (Top Killers), "S nick mortes kills" (Hall of Shame) e
     * "H hora(s Unix) matador guild vítima guild mapa marcas" (mais novo primeiro; matador vazio = desconhecido;
     * marcas = soma de 1 matador nosso, 2 vítima nossa, 4 fogo amigo).
     */
    @Transactional(readOnly = true)
    public String board(String character, String period) {
        reporter(character);
        Span s = span(period);
        Timestamp from = Timestamp.from(s.from()), to = Timestamp.from(s.to());
        StringBuilder out = new StringBuilder();
        String totals = """
            WITH t AS (
              SELECT member_id, sum(k) AS kills, sum(d) AS deaths FROM (
                SELECT killer_member_id AS member_id, 1 AS k, 0 AS d FROM pvp_kill
                 WHERE kill_counts AND killer_member_id IS NOT NULL AND occurred_at>=? AND occurred_at<?
                UNION ALL
                SELECT victim_member_id, 0, 1 FROM pvp_kill
                 WHERE NOT friendly AND victim_member_id IS NOT NULL AND occurred_at>=? AND occurred_at<?) x
              GROUP BY member_id)
            SELECT m.nickname, t.kills, t.deaths FROM t JOIN member m ON m.id=t.member_id
            WHERE m.status='APROVADO' AND m.deleted_at IS NULL AND\s""";
        jdbc.query(totals + "t.kills>0 ORDER BY t.kills DESC, t.deaths, lower(m.nickname) LIMIT " + MAX_ROWS, rs -> {
            row(out, "K", rs.getString(1), rs.getLong(2), rs.getLong(3));
        }, from, to, from, to);
        jdbc.query(totals + "t.deaths>0 ORDER BY t.deaths DESC, t.kills, lower(m.nickname) LIMIT " + MAX_ROWS, rs -> {
            row(out, "S", rs.getString(1), rs.getLong(3), rs.getLong(2));
        }, from, to, from, to);
        jdbc.query("""
            SELECT * FROM pvp_kill WHERE occurred_at>=? AND occurred_at<? ORDER BY occurred_at DESC, id DESC LIMIT\s""" + MAX_ROWS, rs -> {
            int flags = (rs.getObject("killer_member_id") != null ? 1 : 0) + (rs.getObject("victim_member_id") != null ? 2 : 0)
                + (rs.getBoolean("friendly") ? 4 : 0);
            row(out, "H", rs.getTimestamp("occurred_at").toInstant().getEpochSecond(), rs.getString("killer_name"),
                rs.getString("killer_guild"), rs.getString("victim_name"), rs.getString("victim_guild"),
                rs.getString("map_name"), flags);
        }, from, to);
        return out.toString();
    }

    private static void row(StringBuilder out, String kind, Object... fields) {
        out.append(kind);
        for (Object f : fields) out.append('\t').append(f == null ? "" : f.toString().replaceAll("\\p{Cntrl}", " "));
        out.append('\n');
    }
}
