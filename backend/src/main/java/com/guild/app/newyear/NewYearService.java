package com.guild.app.newyear;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.shout.service.GameLanguage;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evento de Ano Novo 2027: enfeites das raças e tops de https://cerberus-games.com/tree, lidos pelas DLLs.
 * <p>
 * A Cerberus barra o IP do site (HTTP 403 desde 15/12/2026), então, como a kbase dos PBs, quem lê é o PC de um membro:
 * a resposta do shout (toda DLL pergunta a cada 5 s) leva o cabeçalho {@link #RELAY_HEADER} com o número de UMA página
 * da lista fixa {@link #PAGES} para UM personagem por vez, no máximo uma página por {@link #RELAY_GAP} no total; a DLL
 * 1.96.0+ lê a página e manda o HTML ({@link #acceptRelay}). Cada página é lida de novo depois de {@link #REFRESH} (a
 * Cerberus atualiza a cada 10-15 min). Só até {@link #endsAt()}.
 */
@Slf4j
@Service
public class NewYearService {
    public static final String RELAY_HEADER = "X-Cerberus-Tree";
    static final Duration RELAY_GAP = Duration.ofSeconds(60), RELAY_SAME = Duration.ofMinutes(5),
            RELAY_POST = Duration.ofSeconds(45), REFRESH = Duration.ofMinutes(12);
    static final int MAX_PAGE = 1024 * 1024;
    static final ZoneId BRT = ZoneId.of("America/Sao_Paulo");
    /** Reset da quest diária (09:00 Moscou) e entrega dos bônus dos tops (00:10 Moscou), em Brasília. */
    static final LocalTime DAILY_RESET = LocalTime.of(3, 0), TOP_BONUS = LocalTime.of(18, 10);
    static final String[] TYPES = {"Toys", "Garland", "Star"}, RACES = {"Bellato", "Cora", "Accretia"};
    /** "Árvore dos Coras": o povo de cada raça, no plural. */
    static final String[] PEOPLE = {"Bellatos", "Coras", "Accretianos"};

    public record Page(NewYearPages.Kind kind, int race) {
        int code() { return kind.ordinal() * 3 + race; }
    }

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final GameLanguage language;
    private final NewYearQuestService quests;
    private final EventMobService eventMobs;
    private final int race;
    private final Instant endsAt;
    /** Os enfeites das 3 raças e os 2 tops da nossa. */
    final List<Page> pages;
    Clock clock = Clock.systemUTC();

    record Decorations(Instant readAt, List<NewYearPages.Decoration> items) {}
    record Board(Instant readAt, List<List<NewYearPages.Entry>> columns) {}

    private final Map<Integer, Decorations> decorations = new ConcurrentHashMap<>();
    private final Map<Integer, Board> boards = new ConcurrentHashMap<>();
    private final Map<String, Asked> asked = new ConcurrentHashMap<>();
    private Instant lastRelay = Instant.EPOCH;

    record Asked(int code, Instant at) {}

    public NewYearService(JdbcTemplate jdbc, MemberRepository members, GameLanguage language, NewYearQuestService quests,
                          EventMobService eventMobs,
                          @Value("${guild.new-year.race:1}") int race,
                          @Value("${guild.new-year.ends-at:2027-01-29T03:00:00Z}") String endsAt) {
        this.jdbc = jdbc;
        this.members = members;
        this.language = language;
        this.quests = quests;
        this.eventMobs = eventMobs;
        this.race = race;
        this.endsAt = Instant.parse(endsAt);
        this.pages = List.of(new Page(NewYearPages.Kind.DECORATION, race), new Page(NewYearPages.Kind.DAY, race),
                new Page(NewYearPages.Kind.TOP, race), new Page(NewYearPages.Kind.DECORATION, (race + 1) % 3),
                new Page(NewYearPages.Kind.DECORATION, (race + 2) % 3));
    }

    public int race() { return race; }
    public Instant endsAt() { return endsAt; }
    public boolean running() { return clock.instant().isBefore(endsAt); }

    @PostConstruct
    void load() {
        try {
            jdbc.query("SELECT code, html, read_at FROM new_year_page", r -> {
                int code = r.getInt(1);
                String html = r.getString(2);
                Instant at = r.getTimestamp(3).toInstant();
                pageOf(code).ifPresent(p -> store(p, html, at, false));
            });
        } catch (RuntimeException e) {
            log.warn("Ano Novo: páginas guardadas ilegíveis: {}", e.getMessage());
        }
    }

    private Optional<Page> pageOf(int code) {
        return pages.stream().filter(p -> p.code() == code).findFirst();
    }

    private Instant readAt(Page p) {
        var value = p.kind() == NewYearPages.Kind.DECORATION ? decorations.get(p.race()) : boards.get(p.code());
        if (value instanceof Decorations d) return d.readAt();
        if (value instanceof Board b) return b.readAt();
        return Instant.EPOCH;
    }

    /**
     * Página que este personagem deve ler agora (valor do cabeçalho {@link #RELAY_HEADER}), ou vazio. Só membro
     * aprovado (quem chama já conferiu), uma página por minuto no total, o mesmo personagem só a cada 5 min.
     */
    public Optional<String> claimRelay(String character, java.util.function.Predicate<String> member) {
        Instant now = clock.instant();
        if (!running() || character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        String key = character.strip().toLowerCase(Locale.ROOT);
        synchronized (asked) {
            if (Duration.between(lastRelay, now).compareTo(RELAY_GAP) < 0) return Optional.empty();
            Asked last = asked.get(key);
            if (last != null && Duration.between(last.at(), now).compareTo(RELAY_SAME) < 0) return Optional.empty();
            Page stale = pages.stream().min(Comparator.comparing(this::readAt)).orElseThrow();
            if (Duration.between(readAt(stale), now).compareTo(REFRESH) < 0) return Optional.empty();
            if (!member.test(character)) return Optional.empty();
            if (asked.size() > 5000) asked.clear();
            lastRelay = now;
            asked.put(key, new Asked(stale.code(), now));
            return Optional.of(Integer.toString(stale.code()));
        }
    }

    /** HTML lido por uma DLL escolhida há pouco para a página {@code code}; false = não foi pedido ou não serve. */
    public boolean acceptRelay(String character, int code, String html) {
        if (character == null || html == null || html.isEmpty() || html.length() > MAX_PAGE) return false;
        Asked a = asked.get(character.strip().toLowerCase(Locale.ROOT));
        if (a == null || a.code() != code || Duration.between(a.at(), clock.instant()).compareTo(RELAY_POST) > 0) return false;
        Optional<Page> page = pageOf(code);
        return page.isPresent() && store(page.get(), html, clock.instant(), true);
    }

    /** Lê e guarda a página; false se ela não é a pedida ou não tem os dados. */
    synchronized boolean store(Page p, String html, Instant at, boolean persist) {
        if (!NewYearPages.isPage(html, p.kind(), p.race())) return false;
        if (p.kind() == NewYearPages.Kind.DECORATION) {
            var items = NewYearPages.decorations(html);
            if (items.isEmpty()) return false;
            Decorations old = decorations.put(p.race(), new Decorations(at, items));
            if (persist && (old == null || !old.items().equals(items)))
                for (var d : items)
                    jdbc.update("INSERT INTO new_year_decoration_sample(race,type,level,points,needed,read_at) VALUES(?,?,?,?,?,?)",
                            p.race(), d.type(), d.level(), d.points(), d.needed(), Timestamp.from(at));
        } else {
            var columns = NewYearPages.board(html);
            if (columns.isEmpty()) return false;
            boards.put(p.code(), new Board(at, columns));
        }
        if (persist)
            jdbc.update("INSERT INTO new_year_page(code,html,read_at) VALUES(?,?,?) ON CONFLICT (code) DO UPDATE SET html=EXCLUDED.html, read_at=EXCLUDED.read_at",
                    p.code(), html, Timestamp.from(at));
        return true;
    }

    // ---- dados para o site e para a DLL ----

    public record BoardEntry(int rank, String name, int points, boolean guild) {}
    public record BoardView(Instant readAt, List<List<BoardEntry>> columns) {}
    public record RaceView(int race, Instant readAt, List<NewYearPages.Decoration> decorations) {}
    /** board: DAY ou TOP; type: 0 Toys, 1 Garland, 2 Star. */
    public record Placement(String nickname, String board, int type, int rank, int points) {}
    public record Sample(int race, int type, int level, Integer points, Instant readAt) {}
    public record Overview(int race, Instant endsAt, boolean running, List<RaceView> races, BoardView day, BoardView top,
                           List<Placement> guild, List<Placement> mine, NewYearQuestService.Stats quests,
                           List<EventMobService.LiveView> liveMobs, List<Sample> history) {}

    public Overview overview(Member viewer) {
        Set<String> guild = guildNicks();
        List<RaceView> races = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            Decorations d = decorations.get(r);
            races.add(new RaceView(r, d == null ? null : d.readAt(), d == null ? List.of() : d.items()));
        }
        List<Placement> placements = placements(guild);
        String me = viewer.getNickname() == null ? "" : viewer.getNickname().strip().toLowerCase(Locale.ROOT);
        List<Sample> history = jdbc.query("SELECT race,type,level,points,read_at FROM new_year_decoration_sample ORDER BY read_at",
                (r, n) -> new Sample(r.getInt(1), r.getInt(2), r.getInt(3), (Integer) r.getObject(4), r.getTimestamp(5).toInstant()));
        return new Overview(race, endsAt, running(), races, view(NewYearPages.Kind.DAY, guild), view(NewYearPages.Kind.TOP, guild),
                placements, placements.stream().filter(p -> p.nickname().toLowerCase(Locale.ROOT).equals(me)).toList(),
                quests.stats(viewer), eventMobs.view(), history);
    }

    private BoardView view(NewYearPages.Kind kind, Set<String> guild) {
        Board b = boards.get(new Page(kind, race).code());
        if (b == null) return new BoardView(null, List.of());
        return new BoardView(b.readAt(), b.columns().stream().map(col -> col.stream()
                .map(e -> new BoardEntry(e.rank(), e.name(), e.points(), guild.contains(e.name().toLowerCase(Locale.ROOT)))).toList()).toList());
    }

    private List<Placement> placements(Set<String> guild) {
        List<Placement> out = new ArrayList<>();
        for (var kind : List.of(NewYearPages.Kind.DAY, NewYearPages.Kind.TOP)) {
            Board b = boards.get(new Page(kind, race).code());
            if (b == null) continue;
            for (int type = 0; type < b.columns().size(); type++)
                for (var e : b.columns().get(type))
                    if (guild.contains(e.name().toLowerCase(Locale.ROOT)))
                        out.add(new Placement(e.name(), kind.name(), type, e.rank(), e.points()));
        }
        out.sort(Comparator.comparingInt(Placement::rank).thenComparing(Placement::board).thenComparingInt(Placement::type));
        return out;
    }

    private Set<String> guildNicks() {
        Set<String> out = new HashSet<>();
        for (Member m : members.findByStatusOrderByPointsDesc(MemberStatus.APROVADO))
            if (m.getDeletedAt() == null && m.getNickname() != null) out.add(m.getNickname().strip().toLowerCase(Locale.ROOT));
        return out;
    }

    /**
     * Seção "ANO NOVO" da ampulheta (DLL 1.96.0), no idioma do personagem. Uma linha por item:
     * {@code L tom esquerda direita} (tom: 0 normal, 1 âmbar, 2 verde, 3 cinza, 4 título). 204 fora do evento.
     */
    public Optional<String> forGame(String character, Member member) {
        if (!running()) return Optional.empty();
        boolean en = language.isEnglish(character);
        Instant now = clock.instant();
        StringBuilder sb = new StringBuilder();
        Decorations d = decorations.get(race);
        line(sb, 4, (en ? RACES[race] + " tree" : "Árvore dos " + PEOPLE[race]), d == null ? "" : ago(d.readAt(), now, en));
        if (d == null) line(sb, 3, en ? "Waiting for the event site" : "Aguardando o site do evento", "");
        else for (var item : d.items()) {
            String right = (en ? "Lv " : "Nv ") + item.level() + "/5";
            if (item.points() != null && item.needed() != null && item.level() < 5)
                right += " · " + thousands(item.points()) + "/" + thousands(item.needed());
            line(sb, item.level() >= 3 ? 2 : 0, TYPES[item.type()], right);
        }
        // Tops: onde eu estou; senão quanto o 30º tem (para entrar no bônus).
        Set<String> guild = guildNicks();
        String me = character.strip().toLowerCase(Locale.ROOT);
        line(sb, 4, en ? "Tops (bonus at 18:10 BRT)" : "Tops (bônus às 18:10)", until(TOP_BONUS, now, en));
        boolean any = false;
        for (var kind : List.of(NewYearPages.Kind.DAY, NewYearPages.Kind.TOP)) {
            Board b = boards.get(new Page(kind, race).code());
            if (b == null) continue;
            for (int type = 0; type < b.columns().size(); type++) {
                var col = b.columns().get(type);
                for (var e : col)
                    if (e.name().toLowerCase(Locale.ROOT).equals(me)) {
                        any = true;
                        line(sb, e.rank() <= 3 ? 1 : 2, boardName(kind, type, en), e.rank() + "º · " + e.points() + " pts");
                    }
            }
        }
        if (!any) {
            Board day = boards.get(new Page(NewYearPages.Kind.DAY, race).code());
            if (day != null) {
                // Quanto o 30º do dia tem + 1, por tipo: o que precisa para entrar no bônus (uma linha por tipo, sem sigla).
                line(sb, 3, en ? "You: outside the daily top 30. To get in:" : "Você: fora do top 30 do dia. Para entrar:", "");
                for (int type = 0; type < day.columns().size(); type++) {
                    var col = day.columns().get(type);
                    int need = col.size() < 30 ? 1 : col.get(29).points() + 1;
                    line(sb, 0, TYPES[type], need + (need == 1 ? " pt" : " pts"));
                }
            }
        }
        // Membros da guild nos tops (os 4 melhores).
        List<Placement> placed = placements(guild).stream().filter(p -> !p.nickname().toLowerCase(Locale.ROOT).equals(me)).toList();
        if (!placed.isEmpty()) {
            long people = placed.stream().map(Placement::nickname).distinct().count();
            line(sb, 4, en ? "Guild in the tops" : "Guild nos tops", people + (en ? " members" : " membros"));
            for (int i = 0; i < placed.size() && i < 4; i++) {
                Placement p = placed.get(i);
                line(sb, 0, p.nickname(), boardName(NewYearPages.Kind.valueOf(p.board()), p.type(), en) + " " + p.rank() + "º");
            }
        }
        // Minhas quests de hoje e o reset da quest diária.
        var mine = quests.today(member);
        line(sb, 4, en ? "Event quests today" : "Quests do evento hoje", Integer.toString(mine.count()));
        if (mine.points() > 0) line(sb, 2, en ? "Site points from quests" : "Pontos do site pelas quests", "+" + mine.points());
        line(sb, 0, en ? "Daily quest reset (03:00 BRT)" : "Reset da quest diária", until(DAILY_RESET, now, en));
        return Optional.of(sb.toString());
    }

    static String boardName(NewYearPages.Kind kind, int type, boolean en) {
        String scope = kind == NewYearPages.Kind.DAY ? (en ? "daily" : "dia") : (en ? "overall" : "geral");
        return TYPES[type] + " " + scope;
    }

    private static void line(StringBuilder sb, int tone, String left, String right) {
        sb.append("L\t").append(tone).append('\t').append(clean(left)).append('\t').append(clean(right)).append('\n');
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    static String thousands(int n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', '.');
    }

    static String ago(Instant at, Instant now, boolean en) {
        long min = Math.max(0, Duration.between(at, now).toMinutes());
        return en ? min + " min ago" : "há " + min + " min";
    }

    /** "em 5h 12m" até o próximo horário de Brasília. */
    static String until(LocalTime time, Instant now, boolean en) {
        ZonedDateTime n = now.atZone(BRT), next = n.toLocalDate().atTime(time).atZone(BRT);
        if (!next.isAfter(n)) next = next.plusDays(1);
        long min = Duration.between(n, next).toMinutes();
        String text = (min >= 60 ? min / 60 + "h " : "") + min % 60 + "m";
        return en ? "in " + text : "em " + text;
    }
}
