package com.guild.app.loot.service;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loot dos membros, lido pela DLL (1.49.0+) no chat do sistema do jogo. Cada membro com a DLL manda as linhas que
 * viu; o site guarda só o loot de membro aprovado. O anúncio do servidor ("has acquired") chega de todo mundo que
 * está online, então a mesma linha de vários membros vira uma só: dentro de {@link #MERGE}, uma linha já gravada
 * que este membro ainda não contou é a mesma. Dois drops iguais vistos pelo mesmo membro continuam dois.
 * Consulta de Administrador+ (Admin → Loot). Guardado por {@link #KEEP}.
 */
@Service
@RequiredArgsConstructor
public class LootService {
    public static final Duration MERGE = Duration.ofMinutes(2);
    public static final Duration KEEP = Duration.ofDays(90);
    public static final int MAX_LINES = 50, MAX_LINE = 300, MAX_ITEM = 120, MAX_SOURCE = 200;

    /** BOX = item que saiu de uma caixa de recompensa aberta (a DLL 1.59.0+ compara as bolsas; não vem do chat). */
    public enum Kind { DROP, PARTY, REWARD, BOX }

    private static final Pattern PREFIX = Pattern.compile("^\\[\\d+]\\s*:\\s*");
    private static final Pattern ACQUIRED = Pattern.compile("^(\\S{1,32}) has acquired (.+?)\\.?$");
    private static final Pattern OBTAINED = Pattern.compile("^(\\S{1,32}) has obtained (\\d{1,6}) (.+?)\\.?$");
    private static final Pattern REWARD = Pattern.compile("^Compensation item for (\\S{1,32}) -\\s*(.+?)\\*?$");
    /** Linha montada pela DLL, não pelo chat: "EliDabliu opened BD 50-65(55) Reward Box(st 1.4) and got 70 Red ...". */
    private static final Pattern BOX = Pattern.compile("^(\\S{1,32}) opened (.{1,200}?) and got (\\d{1,6}) (.+?)$");

    /** Dia da guild: o resumo de BDs junta por dia de Brasília. */
    public static final ZoneId BRT = ZoneId.of("America/Sao_Paulo");

    /**
     * BD pelo nome da recompensa: a caixa traz o nome ("Mid Citadel Reward Box (Cora)(st.1.x)" é da Mid Citadel,
     * "BD 50-65(55) Reward Box(st 1.x)" é da BD 50-55). A ordem importa: "Hora DarkHall"/HDH é a Big Citadel, o
     * "Dark Hall" sozinho é a Small Citadel.
     */
    private static final List<Map.Entry<Pattern, String>> DUNGEONS = List.of(
        Map.entry(Pattern.compile("(?i)big citadel|hora ?dark ?hall|\\bHDH\\b"), "Big Citadel"),
        Map.entry(Pattern.compile("(?i)mid(dle)? citadel"), "Mid Citadel"),
        Map.entry(Pattern.compile("(?i)small citadel|dark ?hall"), "Small Citadel"),
        Map.entry(Pattern.compile("(?i)hell forge"), "Hell Forge"),
        Map.entry(Pattern.compile("(?i)elf hall|hall of elves"), "Elf Hall"),
        Map.entry(Pattern.compile("5[02]-65 ?\\(55\\)|50-55"), "BD 50-55"),
        Map.entry(Pattern.compile("46-50"), "BD 46-50"),
        Map.entry(Pattern.compile("41-48"), "BD 41-48"),
        Map.entry(Pattern.compile("36-45"), "BD 36-45"),
        Map.entry(Pattern.compile("31-35"), "BD 31-35"));

    /** A BD de uma recompensa pelo nome do item; null se o nome não diz. */
    public static String dungeon(String item) {
        if (item == null) return null;
        for (Map.Entry<Pattern, String> d : DUNGEONS) if (d.getKey().matcher(item).find()) return d.getValue();
        return null;
    }

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private Clock clock = Clock.systemUTC();

    /** Testes: relógio fixo. */
    public void useClock(Clock value) { clock = value; }

    /** {@code source} = caixa de onde o item saiu (só BOX). */
    public record Loot(String looter, Kind kind, String item, int quantity, String source) {
        public Loot(String looter, Kind kind, String item, int quantity) { this(looter, kind, item, quantity, null); }
    }

    /** Uma linha do chat do sistema; vazio se não for loot. */
    public static Optional<Loot> parse(String line) {
        if (line == null) return Optional.empty();
        String text = line.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").strip();
        text = PREFIX.matcher(text).replaceFirst("");
        Matcher m = ACQUIRED.matcher(text);
        if (m.matches()) return loot(m.group(1), Kind.DROP, m.group(2), 1);
        m = OBTAINED.matcher(text);
        if (m.matches()) return loot(m.group(1), Kind.PARTY, m.group(3), Integer.parseInt(m.group(2)));
        m = REWARD.matcher(text);
        if (m.matches()) return loot(m.group(1), Kind.REWARD, m.group(2), 1);
        m = BOX.matcher(text);
        if (m.matches()) return loot(m.group(1), Kind.BOX, m.group(4), Integer.parseInt(m.group(3)), m.group(2).strip());
        return Optional.empty();
    }

    private static Optional<Loot> loot(String looter, Kind kind, String item, int quantity) {
        return loot(looter, kind, item, quantity, null);
    }

    private static Optional<Loot> loot(String looter, Kind kind, String item, int quantity, String source) {
        String name = item.strip();
        if (name.isEmpty() || quantity <= 0) return Optional.empty();
        if (name.length() > MAX_ITEM) name = name.substring(0, MAX_ITEM);
        if (source != null && (source.isEmpty() || source.length() > MAX_SOURCE)) return Optional.empty();
        return Optional.of(new Loot(looter, kind, name, quantity, source));
    }

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null;
    }

    private Optional<Member> member(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        return members.findByGameCharacter(character.strip()).stream().filter(LootService::eligible).findFirst();
    }

    /**
     * Linhas mandadas pela DLL de {@code character} (uma por linha). Devolve quantas viraram loot novo; 403 se o
     * personagem não é de membro aprovado.
     */
    @Transactional
    public int ingest(String character, String body) {
        Member reporter = member(character)
            .orElseThrow(() -> new AppException("Personagem sem conta aprovada.", HttpStatus.FORBIDDEN));
        if (body == null || body.isBlank()) return 0;
        Instant now = clock.instant();
        Map<String, Optional<Member>> looters = new HashMap<>();
        int added = 0, lines = 0;
        for (String line : body.split("\n")) {
            if (++lines > MAX_LINES) break;
            if (line.length() > MAX_LINE) continue;
            Optional<Loot> parsed = parse(line);
            if (parsed.isEmpty()) continue;
            Loot loot = parsed.get();
            // A caixa é das bolsas de quem mandou: só vale do próprio personagem.
            if (loot.kind() == Kind.BOX && !loot.looter().equalsIgnoreCase(character.strip())) continue;
            Optional<Member> looter = looters.computeIfAbsent(loot.looter().toLowerCase(Locale.ROOT), k -> member(loot.looter()));
            if (looter.isEmpty()) continue;  // não é membro
            if (record(looter.get().getId(), loot, reporter.getId(), now)) added++;
        }
        return added;
    }

    private boolean record(long memberId, Loot loot, long reporterId, Instant now) {
        // Um por vez por membro: dois envios ao mesmo tempo não gravam o mesmo drop duas vezes.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext('member_loot'), ?)", rs -> {}, (int) memberId);
        List<Long> same = jdbc.queryForList("""
            SELECT l.id FROM member_loot l
            WHERE l.member_id=? AND l.kind=? AND l.item=? AND l.quantity=? AND l.looted_at>?
              AND NOT EXISTS(SELECT 1 FROM member_loot_report r WHERE r.loot_id=l.id AND r.reporter_id=?)
            ORDER BY l.looted_at, l.id LIMIT 1""", Long.class,
            memberId, loot.kind().name(), loot.item(), loot.quantity(), Timestamp.from(now.minus(MERGE)), reporterId);
        if (!same.isEmpty()) {
            jdbc.update("INSERT INTO member_loot_report(loot_id,reporter_id) VALUES(?,?)", same.get(0), reporterId);
            return false;
        }
        Long id = jdbc.queryForObject("""
            INSERT INTO member_loot(member_id,looter,kind,item,quantity,looted_at,reported_by,source)
            VALUES(?,?,?,?,?,?,?,?) RETURNING id""", Long.class,
            memberId, loot.looter(), loot.kind().name(), loot.item(), loot.quantity(), Timestamp.from(now), reporterId,
            loot.source());
        jdbc.update("INSERT INTO member_loot_report(loot_id,reporter_id) VALUES(?,?)", id, reporterId);
        return true;
    }

    /**
     * seenBy = quantos membros com a DLL viram a mesma linha; dungeon = BD da recompensa (REWARD pelo item, BOX pela
     * caixa; null se o nome não diz); source = caixa de onde o item saiu (só BOX).
     */
    public record Row(long id, long memberId, String nickname, String looter, Kind kind, String item, int quantity,
                      Instant lootedAt, int seenBy, String dungeon, String source) {}

    /** Uma página da consulta: {@code total} = linhas no filtro inteiro. */
    public record Page(List<Row> items, long total, int page, int size) {}

    public static final int PAGE_SIZE = 50, MAX_PAGE_SIZE = 200;

    /** Administrador+: loot dos últimos {@code days} dias, mais novo primeiro, de {@code size} em {@code size}. */
    @Transactional(readOnly = true)
    public Page query(String nickname, String item, String kind, int days, int page, int size) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        Instant since = clock.instant().minus(Duration.ofDays(Math.max(1, Math.min(days, KEEP.toDays()))));
        StringBuilder where = new StringBuilder(" FROM member_loot l JOIN member m ON m.id=l.member_id WHERE l.looted_at>?");
        List<Object> args = new ArrayList<>(List.of(Timestamp.from(since)));
        // Vários nicks separados por vírgula, ponto e vírgula ou espaço (nick do jogo não tem espaço): qualquer um serve.
        List<String> nicks = nickname == null ? List.of()
            : Arrays.stream(nickname.split("[,;\\s]+")).filter(s -> !s.isBlank()).limit(20).toList();
        if (!nicks.isEmpty()) {
            where.append(" AND (");
            for (int i = 0; i < nicks.size(); i++) {
                if (i > 0) where.append(" OR ");
                where.append("m.nickname ILIKE ? OR l.looter ILIKE ?");
                String like = "%" + like(nicks.get(i)) + "%";
                args.add(like);
                args.add(like);
            }
            where.append(")");
        }
        if (item != null && !item.isBlank()) {
            where.append(" AND l.item ILIKE ?");
            args.add("%" + like(item) + "%");
        }
        if (kind != null && !kind.isBlank()) {
            Kind k;
            try { k = Kind.valueOf(kind.strip().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException e) { throw new AppException("Tipo inválido.", HttpStatus.BAD_REQUEST); }
            where.append(" AND l.kind=?");
            args.add(k.name());
            // Tipo Caixa: só a recompensa final. A caixa que saiu de outra caixa (Normal DarkHall Box, Mid Citadel
            // Normal Reward Box…) ainda vai ser aberta, e o que sair dela entra de novo.
            if (k == Kind.BOX) where.append(" AND l.item !~* '(reward|darkhall) box'");
        }
        int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int pageIndex = Math.max(0, page);
        Long total = jdbc.queryForObject("SELECT count(*)" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((long) pageIndex * pageSize);
        List<Row> items = jdbc.query("""
            SELECT l.id,l.member_id,m.nickname,l.looter,l.kind,l.item,l.quantity,l.looted_at,l.source,
                   (SELECT count(*) FROM member_loot_report r WHERE r.loot_id=l.id) AS seen""" + where
                + " ORDER BY l.looted_at DESC, l.id DESC LIMIT ? OFFSET ?",
            (r, n) -> new Row(r.getLong("id"), r.getLong("member_id"), r.getString("nickname"),
                r.getString("looter"), Kind.valueOf(r.getString("kind")), r.getString("item"), r.getInt("quantity"),
                r.getTimestamp("looted_at").toInstant(), r.getInt("seen"),
                switch (r.getString("kind")) {
                    case "REWARD" -> dungeon(r.getString("item"));
                    case "BOX" -> dungeon(r.getString("source"));
                    default -> null;
                }, r.getString("source")), pageArgs.toArray());
        return new Page(items, total == null ? 0 : total, pageIndex, pageSize);
    }

    /**
     * Caixas da mesma BD com até este intervalo entre uma e a próxima são da mesma vez: no fim da BD chegam juntas a
     * caixa da BD, a das quests da BD (1 ou 2) e a do Epic. Uma BD inteira leva bem mais que isso.
     */
    public static final Duration RUN_GAP = Duration.ofMinutes(10);

    /**
     * Um membro numa BD num dia de Brasília: {@code runs} = vezes que terminou (caixas juntas em {@link #RUN_GAP}
     * contam uma), {@code rewards} = caixas recebidas, a primeira e a última hora e os itens.
     */
    public record DungeonDay(LocalDate day, long memberId, String nickname, String dungeon, int runs, int rewards,
                             Instant firstAt, Instant lastAt, List<String> items) {}

    /**
     * Administrador+: BDs terminadas com recompensa, por dia de Brasília, membro e BD, de hoje e dos {@code days}-1
     * dias antes. Sai de cada "Compensation item" que a DLL leu; recompensa sem BD no nome fica como "Outra".
     */
    @Transactional(readOnly = true)
    public List<DungeonDay> dungeons(int days) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        int span = Math.max(1, Math.min(days, (int) KEEP.toDays()));
        Instant since = LocalDate.now(clock.withZone(BRT)).minusDays(span - 1L).atStartOfDay(BRT).toInstant();
        record Key(LocalDate day, long memberId, String dungeon) {}
        Map<Key, DungeonDay> out = new LinkedHashMap<>();
        jdbc.query("""
            SELECT l.member_id,m.nickname,l.item,l.looted_at FROM member_loot l JOIN member m ON m.id=l.member_id
            WHERE l.kind='REWARD' AND l.looted_at>=? ORDER BY l.looted_at, l.id""", rs -> {
            long memberId = rs.getLong("member_id");
            String item = rs.getString("item");
            Instant at = rs.getTimestamp("looted_at").toInstant();
            String dungeon = Optional.ofNullable(dungeon(item)).orElse("Outra");
            Key key = new Key(at.atZone(BRT).toLocalDate(), memberId, dungeon);
            DungeonDay old = out.get(key);
            if (old == null) {
                out.put(key, new DungeonDay(key.day(), memberId, rs.getString("nickname"), dungeon, 1, 1, at, at,
                    new ArrayList<>(List.of(item))));
            } else {
                old.items().add(item);
                boolean sameRun = !at.isAfter(old.lastAt().plus(RUN_GAP));
                out.put(key, new DungeonDay(old.day(), memberId, old.nickname(), dungeon,
                    old.runs() + (sameRun ? 0 : 1), old.rewards() + 1, old.firstAt(), at, old.items()));
            }
        }, Timestamp.from(since));
        return out.values().stream()
            .sorted(Comparator.comparing(DungeonDay::day).reversed()
                .thenComparing(DungeonDay::nickname, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(DungeonDay::firstAt))
            .toList();
    }

    private static String like(String text) {
        return text.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** Todo dia às 04:10: apaga o que passou de {@link #KEEP}. */
    @Scheduled(cron = "0 10 4 * * *")
    @Transactional
    public void prune() {
        jdbc.update("DELETE FROM member_loot WHERE looted_at<?", Timestamp.from(clock.instant().minus(KEEP)));
    }
}
