package com.guild.app.enemy.service;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.characterstatus.repository.CharacterStatusRepository;
import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Radar de guilds inimigas. O Admin/Líder cadastra o nome exato das guilds no site; a DLL de cada membro recebe
 * essa lista junto do status da raid/guild (RaidLiveService, fx=6), lê o nome da guild de quem está por perto e
 * manda de volta quem é de uma guild da lista. O site junta o que todos viram e devolve os pontos vermelhos para
 * todas as DLLs. As posições ficam só em memória.
 */
@Service
public class EnemyRadarService {
    /** Guilds na lista, no máximo. */
    public static final int MAX_GUILDS = 30;
    /** Inimigos por envio de uma DLL, no máximo (o resto é ignorado). */
    public static final int MAX_PER_REPORT = 100;
    /** Ponto vermelho no mapa do jogo: visto há no máximo isso. */
    public static final Duration GAME_FRESH = Duration.ofSeconds(15);
    /** Lista "vistos agora" do site: some depois disso. */
    public static final Duration SITE_KEEP = Duration.ofMinutes(10);
    /** Seta automática: inimigo visto há no máximo isso (depois disso saiu da visão de todos e a seta pula). */
    public static final Duration AUTO_FRESH = Duration.ofSeconds(8);
    /** Seta automática: inimigo que morreu não volta a ser escolhido por esse tempo (ele fica caído no chão). */
    public static final Duration DEAD_SKIP = Duration.ofSeconds(90);
    private static final Pattern NAME = Pattern.compile("[\\x21-\\x7e]{1,16}");

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final CharacterStatusRepository statuses;
    private final AuditLogService audit;
    Clock clock = Clock.systemUTC();

    public EnemyRadarService(JdbcTemplate jdbc, MemberRepository members, CharacterStatusRepository statuses,
                             AuditLogService audit) {
        this.jdbc = jdbc;
        this.members = members;
        this.statuses = statuses;
        this.audit = audit;
    }

    /** Posição como o mapa do jogo usa: índice do mapa e X/Z no mundo. */
    public record Spot(int map, int x, int z) {}
    /**
     * Um inimigo que a DLL viu: nick e guild como o jogo escreve, X/Z no mundo (o mapa é o de quem viu) e o serial
     * do jogador no servidor do jogo (igual em todos os clientes; 0 = DLL antiga, sem seta automática).
     */
    public record Seen(String nick, String guild, int x, int z, long serial) {}
    private record Sighting(String nick, String guild, Spot spot, Instant at, long reporterId, String reporter,
                            long serial, Spot from) {}

    /** ally = guild nossa (barra de HP em cima, DLL fx=7); senão, inimiga do radar. */
    public record EnemyGuild(long id, String name, Instant createdAt, boolean ally) {}
    /** Para o site: onde = mapa/região de quem viu (último envio de local da DLL dele). */
    public record SightingView(String nick, String guild, String map, String region, String seenBy, long ageSeconds) {}
    /** Inimigo em destaque: ícone em cima do ponto dele no Mapa Geral e no mapa do jogo (1 coroa, 2 caveira, 3 estrela, 4 X). */
    public record Highlight(long id, String nick, int icon, Instant createdAt) {}
    public record NewHighlight(String nick, Integer icon) {}
    public record View(boolean canConfigure, boolean gamePointsEnabled, List<EnemyGuild> guilds, List<SightingView> sightings, List<Highlight> highlights) {}
    /** Inimigos em destaque, no máximo. */
    public static final int MAX_HIGHLIGHTS = 50;
    public record NewGuild(String name, boolean ally) {
        public NewGuild(String name) { this(name, false); }
    }

    private final Map<String, Sighting> sightings = new ConcurrentHashMap<>();
    private volatile List<String> names;
    private volatile List<String> allies;
    private volatile List<Highlight> highlighted;
    /** Seta automática: serial do inimigo que está com ela (0 = nenhum) e os que morreram há pouco. */
    private long autoSerial;
    private final Map<Long, Instant> dead = new HashMap<>();

    // ---------------------------------------------------------------- DLL

    /** Nomes das guilds na lista (cache; recarrega quando o site muda a lista). */
    public List<String> guildNames() {
        var current = names;
        if (current != null) return current;
        synchronized (this) {
            if (names == null)
                names = List.copyOf(jdbc.queryForList("SELECT name FROM enemy_guild WHERE NOT ally ORDER BY name", String.class));
            return names;
        }
    }

    /** Nomes das guilds aliadas (cache; recarrega quando o site muda a lista). */
    public List<String> allyNames() {
        var current = allies;
        if (current != null) return current;
        synchronized (this) {
            if (allies == null)
                allies = List.copyOf(jdbc.queryForList("SELECT name FROM enemy_guild WHERE ally ORDER BY name", String.class));
            return allies;
        }
    }

    /**
     * Guarda o que a DLL de um membro viu. Só entra quem é de uma guild da lista (o nome tem que bater certinho);
     * sem posição de quem viu, não há em que mapa pôr o ponto, e o envio é ignorado.
     */
    public void report(Member reporter, Spot here, List<Seen> seen) {
        store(reporter.getId(), reporter.getNickname(), here, seen);
    }

    /**
     * O que a DLL de um aliado (allyinfo, sem conta no site) viu: entra igual, com quem viu = "nick (guild)".
     * Sem id de membro, a lista do site não sabe o mapa/região de quem viu.
     */
    public void reportFromAlly(String reporter, Spot here, List<Seen> seen) {
        store(0, reporter, here, seen);
    }

    private void store(long reporterId, String reporterName, Spot here, List<Seen> seen) {
        if (here == null || seen.isEmpty()) return;
        var watched = new HashSet<>(guildNames());
        if (watched.isEmpty()) return;
        Instant now = clock.instant();
        int taken = 0;
        for (Seen s : seen) {
            if (taken++ >= MAX_PER_REPORT) break;
            if (!watched.contains(s.guild())) continue;
            sightings.put(s.nick().toLowerCase(Locale.ROOT),
                new Sighting(s.nick(), s.guild(), new Spot(here.map(), s.x(), s.z()), now, reporterId, reporterName,
                    s.serial(), here));
        }
    }

    /**
     * Seta automática (MarkerService, quando nenhum Líder/Admin marcou na mão): fica no mesmo inimigo enquanto
     * algum membro ainda o vê; quando ele morre ou some da visão de todos, vai para o inimigo mais perto de quem
     * o viu. Vazio = nenhum inimigo com serial visto agora.
     */
    public synchronized OptionalLong autoTarget() {
        Instant now = clock.instant();
        dead.values().removeIf(until -> !until.isAfter(now));
        var watched = new HashSet<>(guildNames());
        Sighting keep = null, best = null;
        long bestDistance = Long.MAX_VALUE;
        for (Sighting s : sightings.values()) {
            if (s.serial() <= 0 || !watched.contains(s.guild()) || dead.containsKey(s.serial())) continue;
            if (Duration.between(s.at(), now).compareTo(AUTO_FRESH) > 0) continue;
            if (s.serial() == autoSerial) keep = s;
            long dx = (long) s.spot().x() - s.from().x(), dz = (long) s.spot().z() - s.from().z();
            long distance = dx * dx + dz * dz;
            if (distance < bestDistance || (distance == bestDistance && best != null && s.serial() < best.serial())) {
                best = s;
                bestDistance = distance;
            }
        }
        Sighting pick = keep != null ? keep : best;
        autoSerial = pick == null ? 0 : pick.serial();
        return pick == null ? OptionalLong.empty() : OptionalLong.of(pick.serial());
    }

    /** Uma DLL viu o alvo da seta automática morto: a seta vai para o próximo. */
    public synchronized void killed(long serial) {
        if (serial <= 0) return;
        if (dead.size() > 1000) dead.clear();
        dead.put(serial, clock.instant().plus(DEAD_SKIP));
        if (autoSerial == serial) autoSerial = 0;
    }

    /**
     * Linhas para a DLL (fx=6): "W<TAB>guild" por guild da lista e "X<TAB>nick<TAB>guild<TAB>mapa,x,z<TAB>idade"
     * por inimigo visto nos últimos {@link #GAME_FRESH}. Com withAllies (fx=7), antes vem "A<TAB>guild" por guild
     * aliada (a DLL desenha a barra de HP de quem é dessas guilds); a DLL com fx=6 recusaria a linha "A".
     * Sem withSightings (quem não vê o Mapa Geral: nem Líder/Admin nem da lista do Admin) vão só as linhas "W", que a
     * DLL usa para saber quem reportar; os pontos vermelhos ("X") ficam de fora.
     */
    public String gameLines(boolean withAllies, boolean withSightings) {
        var out = new StringBuilder();
        if (withAllies) for (String name : allyNames()) out.append("A\t").append(name).append('\n');
        var watched = guildNames();
        for (String name : watched) out.append("W\t").append(name).append('\n');
        if (watched.isEmpty() || !withSightings || !gamePointsEnabled()) return out.toString();
        Instant now = clock.instant();
        for (Sighting s : sightings.values()) {
            long age = Duration.between(s.at(), now).toSeconds();
            if (age < 0 || age > GAME_FRESH.toSeconds() || !watched.contains(s.guild())) continue;
            out.append("X\t").append(s.nick()).append('\t').append(s.guild()).append('\t')
                .append(s.spot().map()).append(',').append(s.spot().x()).append(',').append(s.spot().z())
                .append('\t').append(age).append('\n');
        }
        return out.toString();
    }

    /**
     * Janela de mapas da DLL (Admin/Líder, MapOverviewService): "X<TAB>nick<TAB>guild<TAB>mapa,x,z<TAB>idade<TAB>quem viu"
     * de cada inimigo visto nos últimos {@link #SITE_KEEP} (o mesmo tempo da lista do site), de todos os mapas.
     */
    public String overviewLines() {
        if (!gamePointsEnabled()) return "";
        var watched = new HashSet<>(guildNames());
        if (watched.isEmpty()) return "";
        Instant now = clock.instant();
        var out = new StringBuilder();
        for (Sighting s : sightings.values()) {
            long age = Duration.between(s.at(), now).toSeconds();
            if (age < 0 || age > SITE_KEEP.toSeconds() || !watched.contains(s.guild())) continue;
            out.append("X\t").append(s.nick()).append('\t').append(s.guild()).append('\t')
                .append(s.spot().map()).append(',').append(s.spot().x()).append(',').append(s.spot().z())
                .append('\t').append(age).append('\t').append(s.reporter().replaceAll("[\\p{Cntrl}]", " ")).append('\n');
        }
        return out.toString();
    }

    /** Inimigos em destaque (cache; recarrega quando o site muda a lista). */
    public List<Highlight> highlights() {
        var current = highlighted;
        if (current != null) return current;
        synchronized (this) {
            if (highlighted == null)
                highlighted = List.copyOf(jdbc.query("SELECT id, nick, icon, created_at FROM enemy_highlight ORDER BY lower(nick)",
                    (r, n) -> new Highlight(r.getLong(1), r.getString(2), r.getInt(3), r.getTimestamp(4).toInstant())));
            return highlighted;
        }
    }

    /**
     * Mapa Geral da DLL, v=3 (Cerberus 1.89.0 / allyinfo 1.3.0): "K<TAB>nick<TAB>ícone" por inimigo em destaque. A DLL
     * desenha o ícone em cima do ponto vermelho de quem tem esse nick (sem diferença de maiúsculas) e põe por cima dos outros.
     */
    public String highlightLines() {
        var out = new StringBuilder();
        for (Highlight h : highlights()) out.append("K\t").append(h.nick()).append('\t').append(h.icon()).append('\n');
        return out.toString();
    }

    @Scheduled(fixedDelay = 60_000)
    public void prune() {
        Instant limit = clock.instant().minus(SITE_KEEP);
        sightings.values().removeIf(s -> s.at().isBefore(limit));
    }

    // ---------------------------------------------------------------- site

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }

    private Member member(MemberPrincipal actor) {
        Member m = members.findById(actor.getId()).orElseThrow(() -> new AppException("Membro não encontrado", HttpStatus.NOT_FOUND));
        if (!eligible(m)) throw new AppException("Acesso negado", HttpStatus.FORBIDDEN);
        return m;
    }

    private Member configurer(MemberPrincipal actor) {
        Member m = member(actor);
        if (!m.getRole().isAtLeast(Role.ADMINISTRADOR)) throw new AppException("Só Admin ou Líder mexe na lista de guilds.", HttpStatus.FORBIDDEN);
        return m;
    }

    /** Todo membro aprovado vê a lista e quem foi visto; só Admin/Líder edita. */
    @Transactional(readOnly = true)
    public View view(MemberPrincipal actor) {
        Member m = member(actor);
        return view(m.getRole().isAtLeast(Role.ADMINISTRADOR));
    }

    public record SettingsUpdate(@jakarta.validation.constraints.NotNull Boolean gamePointsEnabled) {}

    public boolean gamePointsEnabled() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT game_points_enabled FROM enemy_radar_settings WHERE id=1", Boolean.class));
    }

    @Transactional
    public View updateSettings(SettingsUpdate body, MemberPrincipal actor) {
        Member admin = configurer(actor);
        if (body == null || body.gamePointsEnabled() == null)
            throw new AppException("Informe se os pontos vermelhos estão ligados.", HttpStatus.BAD_REQUEST);
        jdbc.update("UPDATE enemy_radar_settings SET game_points_enabled=? WHERE id=1", body.gamePointsEnabled());
        audit.log(AuditLogType.ENEMY_GUILD_UPDATED, admin, null, Map.of("gamePointsEnabled", body.gamePointsEnabled()));
        return view(true);
    }

    private View view(boolean canConfigure) {
        var guilds = jdbc.query("SELECT id, name, created_at, ally FROM enemy_guild ORDER BY ally, lower(name), name",
            (r, n) -> new EnemyGuild(r.getLong(1), r.getString(2), r.getTimestamp(3).toInstant(), r.getBoolean(4)));
        return new View(canConfigure, gamePointsEnabled(), guilds, sightingViews(), highlights());
    }

    private List<SightingView> sightingViews() {
        Instant now = clock.instant();
        var watched = new HashSet<>(guildNames());
        var where = new HashMap<Long, String[]>();
        return sightings.values().stream()
            .filter(s -> watched.contains(s.guild()) && !s.at().isBefore(now.minus(SITE_KEEP)))
            .sorted(Comparator.comparing(Sighting::at).reversed())
            .map(s -> {
                String[] place = s.reporterId() <= 0 ? new String[]{null, null}
                    : where.computeIfAbsent(s.reporterId(), id -> statuses.findFirstByMemberIdOrderByUpdatedAtDesc(id)
                    .map(c -> new String[]{c.getMapName(), c.getRegionName()}).orElse(new String[]{null, null}));
                return new SightingView(s.nick(), s.guild(), place[0], place[1], s.reporter(),
                    Math.max(0, Duration.between(s.at(), now).toSeconds()));
            })
            .toList();
    }

    @Transactional
    public View add(NewGuild body, MemberPrincipal actor) {
        Member admin = configurer(actor);
        String name = body == null || body.name() == null ? "" : body.name().strip();
        if (!NAME.matcher(name).matches())
            throw new AppException("Nome da guild: até 16 letras, números ou símbolos, sem espaço.", HttpStatus.BAD_REQUEST);
        boolean ally = body.ally();
        Integer total = jdbc.queryForObject("SELECT count(*) FROM enemy_guild WHERE ally=?", Integer.class, ally);
        if (total != null && total >= MAX_GUILDS)
            throw new AppException(ally ? "Lista de guilds aliadas cheia." : "Lista de guilds inimigas cheia.", HttpStatus.BAD_REQUEST);
        Boolean existing = jdbc.query("SELECT ally FROM enemy_guild WHERE name=?", (r, n) -> r.getBoolean(1), name).stream().findFirst().orElse(null);
        if (existing != null)
            throw new AppException(existing ? "Essa guild já está na lista de aliadas." : "Essa guild já está no radar de inimigas.", HttpStatus.CONFLICT);
        jdbc.update("INSERT INTO enemy_guild(name, created_by, ally) VALUES(?, ?, ?)", name, admin.getId(), ally);
        names = null;
        allies = null;
        audit.log(AuditLogType.ENEMY_GUILD_UPDATED, admin, null, Map.of("guild", name, "ally", ally));
        return view(true);
    }

    /** Destaca um inimigo pelo nick; o mesmo nick de novo só troca o ícone. */
    @Transactional
    public View addHighlight(NewHighlight body, MemberPrincipal actor) {
        Member admin = configurer(actor);
        String nick = body == null || body.nick() == null ? "" : body.nick().strip();
        int icon = body == null || body.icon() == null ? 1 : body.icon();
        if (!NAME.matcher(nick).matches())
            throw new AppException("Nick: até 16 letras, números ou símbolos, sem espaço.", HttpStatus.BAD_REQUEST);
        if (icon < 1 || icon > 4) throw new AppException("Ícone inválido.", HttpStatus.BAD_REQUEST);
        Long existing = jdbc.query("SELECT id FROM enemy_highlight WHERE lower(nick)=lower(?)", (r, n) -> r.getLong(1), nick)
            .stream().findFirst().orElse(null);
        if (existing != null) {
            jdbc.update("UPDATE enemy_highlight SET nick=?, icon=? WHERE id=?", nick, icon, existing);
        } else {
            Integer total = jdbc.queryForObject("SELECT count(*) FROM enemy_highlight", Integer.class);
            if (total != null && total >= MAX_HIGHLIGHTS) throw new AppException("Lista de destaques cheia.", HttpStatus.BAD_REQUEST);
            jdbc.update("INSERT INTO enemy_highlight(nick, icon, created_by) VALUES(?, ?, ?)", nick, icon, admin.getId());
        }
        highlighted = null;
        audit.log(AuditLogType.ENEMY_GUILD_UPDATED, admin, null, Map.of("highlight", nick, "icon", icon));
        return view(true);
    }

    @Transactional
    public View removeHighlight(long id, MemberPrincipal actor) {
        Member admin = configurer(actor);
        String nick = jdbc.query("SELECT nick FROM enemy_highlight WHERE id=?", (r, n) -> r.getString(1), id).stream().findFirst()
            .orElseThrow(() -> new AppException("Destaque não encontrado.", HttpStatus.NOT_FOUND));
        jdbc.update("DELETE FROM enemy_highlight WHERE id=?", id);
        highlighted = null;
        audit.log(AuditLogType.ENEMY_GUILD_UPDATED, admin, null, Map.of("highlight", nick, "removed", true));
        return view(true);
    }

    @Transactional
    public View remove(long id, MemberPrincipal actor) {
        Member admin = configurer(actor);
        String name = jdbc.query("SELECT name FROM enemy_guild WHERE id=?", (r, n) -> r.getString(1), id).stream().findFirst()
            .orElseThrow(() -> new AppException("Guild não encontrada.", HttpStatus.NOT_FOUND));
        jdbc.update("DELETE FROM enemy_guild WHERE id=?", id);
        names = null;
        allies = null;
        sightings.values().removeIf(s -> s.guild().equals(name));
        audit.log(AuditLogType.ENEMY_GUILD_UPDATED, admin, null, Map.of("guild", name, "removed", true));
        return view(true);
    }
}
