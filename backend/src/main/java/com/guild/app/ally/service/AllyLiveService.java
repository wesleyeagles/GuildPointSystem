package com.guild.app.ally.service;

import com.guild.app.common.exception.AppException;
import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.raid.service.MapOverviewService;
import com.guild.app.raid.service.RaidLiveService;
import com.guild.app.raid.service.RaidLiveService.Position;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * DLL dos aliados (allyinfo). Quem tem a DLL envia, sem conta no site e sem chave, pelo nome do personagem:
 * onde está, os inimigos do radar que vê por perto e a vida dos PBs (mesmo morto). Em troca recebe a lista de guilds
 * inimigas e de bosses (para saber o que procurar) e se pode abrir o Mapa Geral. Tudo só em memória.
 * <p>
 * Corpo (linhas; desconhecidas ou mal formadas são ignoradas, para DLL nova falar com site antigo):
 * <ul>
 *   <li>{@code N guild}: guild do próprio personagem (vazio = sem guild);</li>
 *   <li>{@code L mapa x z}: posição (sem ela, inimigos e PBs não têm mapa e são ignorados);</li>
 *   <li>{@code X nick guild x z [serial]}: jogador de guild inimiga por perto;</li>
 *   <li>{@code H serial x z hp nome}: boss da lista vivo por perto (hp 0..100, -1 = não leu);</li>
 *   <li>{@code D serial nome}: o jogo marcou a morte do boss.</li>
 * </ul>
 * Resposta: {@code V 1|0} (pode abrir o Mapa Geral), {@code W guild} por guild inimiga, {@code K nome} por boss.
 */
@Service
public class AllyLiveService {
    /** Aliado no Mapa Geral: enviou há no máximo isso. */
    public static final Duration ONLINE = Duration.ofSeconds(15);
    static final int MAX_LINES = 5 + EnemyRadarService.MAX_PER_REPORT + 50;
    static final int MAX_ALLIES = 1000;

    private final EnemyRadarService enemies;
    private final PbLiveService pbs;
    private final MapOverviewViewerService viewers;
    /** Líder/Admin também abrem o Mapa Geral pela allyinfo (o MapOverviewService usa este serviço: lazy, sem ciclo). */
    private final ObjectProvider<MapOverviewService> overview;
    Clock clock = Clock.systemUTC();

    public AllyLiveService(EnemyRadarService enemies, PbLiveService pbs, MapOverviewViewerService viewers,
                           ObjectProvider<MapOverviewService> overview) {
        this.enemies = enemies;
        this.pbs = pbs;
        this.viewers = viewers;
        this.overview = overview;
    }

    /** Mesma regra do Mapa Geral: Líder/Admin sempre e a lista do Admin. */
    private boolean canView(String character) {
        MapOverviewService service = overview.getIfAvailable();
        return service != null ? service.canView(character) : viewers.isViewer(character);
    }

    private record Ally(String nick, String guild, Position position, Instant at) {}
    private final Map<String, Ally> allies = new ConcurrentHashMap<>();

    /** Nome como o jogo escreve: até 16 caracteres visíveis, sem espaço. */
    static boolean gameName(String text) {
        return text != null && !text.isEmpty() && text.length() <= 16 && text.chars().allMatch(c -> c > 0x20 && c < 0x7F);
    }

    public String report(String character, String body) {
        if (!gameName(character)) throw new AppException("Personagem inválido.", HttpStatus.BAD_REQUEST);
        String[] lines = body == null || body.isBlank() ? new String[0] : body.replace("\r", "").split("\n");
        if (lines.length > MAX_LINES) throw new AppException("Linhas demais.", HttpStatus.BAD_REQUEST);
        String guild = "";
        Position here = null;
        for (String line : lines) {
            if (line.startsWith("N\t") && gameName(line.substring(2))) guild = line.substring(2);
            else if (line.startsWith("L\t")) here = position(line.substring(2));
        }
        Instant now = clock.instant();
        String key = character.toLowerCase(Locale.ROOT);
        if (here != null && (allies.containsKey(key) || allies.size() < MAX_ALLIES)) allies.put(key, new Ally(character, guild, here, now));
        else if (here == null) allies.remove(key);

        if (here != null) {
            var seen = new ArrayList<EnemyRadarService.Seen>();
            for (String line : lines) {
                String[] f = line.split("\t", -1);
                if (f[0].equals("X") && seen.size() < EnemyRadarService.MAX_PER_REPORT) {
                    try { seen.add(RaidLiveService.parseEnemy(line.substring(2))); } catch (AppException ignored) { }
                } else if (f[0].equals("H") && f.length == 6) {
                    try {
                        long serial = Long.parseLong(f[1]);
                        int x = Integer.parseInt(f[2]), z = Integer.parseInt(f[3]), hp = Integer.parseInt(f[4]);
                        if (serial >= 0 && Math.abs(x) <= 1_000_000 && Math.abs(z) <= 1_000_000)
                            pbs.alive(here.map(), serial, x, z, hp, f[5].strip());
                    } catch (NumberFormatException ignored) { }
                } else if (f[0].equals("D") && f.length == 3) {
                    try { pbs.died(here.map(), Long.parseLong(f[1]), f[2].strip()); } catch (NumberFormatException ignored) { }
                }
            }
            String reporter = guild.isEmpty() ? character : character + " (" + guild + ")";
            enemies.reportFromAlly(reporter, new EnemyRadarService.Spot(here.map(), here.x(), here.z()), seen);
        }

        var out = new StringBuilder("V\t").append(canView(character) ? 1 : 0).append('\n');
        for (String name : enemies.guildNames()) out.append("W\t").append(name).append('\n');
        for (String name : pbs.sortedBossNames()) out.append("K\t").append(name).append('\n');
        return out.toString();
    }

    private static Position position(String text) {
        try { return RaidLiveService.parsePosition(text); } catch (AppException e) { return null; }
    }

    /** Mapa Geral (v=2): "A<TAB>nick<TAB>guild<TAB>mapa,x,z<TAB>idade" de cada aliado online (guild "-" = sem guild). */
    public String overviewLines() {
        Instant now = clock.instant();
        var out = new StringBuilder();
        for (Ally a : allies.values()) {
            long age = Duration.between(a.at(), now).toSeconds();
            if (age < 0 || age > ONLINE.toSeconds()) continue;
            Position p = a.position();
            out.append("A\t").append(a.nick()).append('\t').append(a.guild().isEmpty() ? "-" : a.guild()).append('\t')
                .append(p.map()).append(',').append(p.x()).append(',').append(p.z()).append('\t').append(age).append('\n');
        }
        return out.toString();
    }

    @Scheduled(fixedDelay = 60_000)
    public void prune() {
        Instant limit = clock.instant().minus(Duration.ofMinutes(2));
        allies.values().removeIf(a -> a.at().isBefore(limit));
    }
}
