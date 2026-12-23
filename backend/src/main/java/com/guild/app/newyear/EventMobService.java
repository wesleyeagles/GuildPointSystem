package com.guild.app.newyear;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mobs do evento de Ano Novo vistos pelas DLLs em Ether of Heaven (mapa 10), ao vivo e só em memória: eles renascem
 * o tempo todo, então nunca entram no mapa de recursos (resource_spawn, pontos para sempre).
 * <ul>
 *   <li>Mobs do evento (nomes do cliente, NDCharacter.edf de 21/12/2026): "[A1] Weak Snowman" … "[E3] Strong Elf".
 *       A letra é o tipo (A Snowman, B Gift, C Winter Beast, D Ice Monster, E Elf) e o número é o grau.</li>
 *   <li>Árvores: "Tree with Toys|Garlands|Stars", "New Year Tree with …" (grau {@link #TREE}) e os restos que nascem
 *       quando ela morre, "Mini-Tree:ToysRemnants" etc. (grau {@link #MINI_TREE}).</li>
 * </ul>
 * A DLL 1.96.0 manda cada um de novo a cada 30 s enquanto está perto (linha S do mapa de recursos) e avisa a morte
 * (linha D). Sem notícia por {@link #TTL}, some. Todo membro aprovado recebe a lista (linhas E), não só a lista de
 * recursos: a ideia é a guild achar os GR3 (únicos que soltam a Big New Year Gift Box) e os Mini-Trees.
 */
@Service
public class EventMobService {
    public static final int MAP = 10;
    public static final int TREE = 4, MINI_TREE = 5;
    /** Grau mínimo que vai para o jogo: GR1 é muito comum (encheria o mapa). */
    public static final int MIN_GRADE_SHOWN = 2;
    static final Duration TTL = Duration.ofSeconds(75);
    static final int MAX_LIVE = 2000, MAX_LINES = 300;

    private static final Pattern MOB = Pattern.compile("\\[([A-E])([1-3])\\] (Weak|Normal|Strong) (Snowman|Gift|Winter Beast|Ice Monster|Elf)");

    record Live(long serial, String name, int grade, int x, int z, Instant firstSeen, Instant lastSeen) {}
    /** Posição que um membro perto viu vazia: o mesmo mob parado ali é fantasma (objeto velho no cliente de alguém). */
    record Ghost(int x, int z, Instant until) {}
    /** Linha H: só vale para o mob que estava a até esta distância do lugar vazio; o fantasma fica ignorado por GHOST. */
    static final int ABSENT_RANGE = 200, GHOST_SLACK = 40;
    static final Duration GHOST = Duration.ofMinutes(10), ABSENT_GRACE = Duration.ofSeconds(2);

    private final Map<String, Live> live = new ConcurrentHashMap<>();
    private final Map<String, Ghost> ghosts = new ConcurrentHashMap<>();
    Clock clock = Clock.systemUTC();

    /** Grau do mob de evento pelo nome (1..3, {@link #TREE}, {@link #MINI_TREE}); 0 = não é do evento. */
    public static int grade(String name) {
        if (name == null) return 0;
        Matcher m = MOB.matcher(name);
        if (m.matches()) return m.group(2).charAt(0) - '0';
        if (name.startsWith("Mini-Tree:")) return name.length() <= 40 ? MINI_TREE : 0;
        if (name.equals("Tree with Toys") || name.equals("Tree with Garlands") || name.equals("Tree with Stars")
                || name.equals("New Year Tree with Toys") || name.equals("New Year Tree with Garlands")
                || name.equals("New Year Tree with Stars")) return TREE;
        return 0;
    }

    public static boolean isEventMob(String name) { return grade(name) > 0; }

    private static String key(long serial, String name) { return serial + "\t" + name; }

    /** Linha S de um mob do evento (já conferido com {@link #isEventMob}). */
    public void seen(long serial, String name, int x, int z) {
        Instant now = clock.instant();
        if (live.size() >= MAX_LIVE) sweep(now);
        if (live.size() >= MAX_LIVE) return;
        Ghost ghost = ghosts.get(key(serial, name));
        if (ghost != null) {
            // Mesmo mob no mesmo lugar que alguém perto viu vazio: relato velho, ignora. Mexeu ou passou o prazo: vale de novo.
            if (now.isBefore(ghost.until()) && Math.abs(x - ghost.x()) + Math.abs(z - ghost.z()) <= GHOST_SLACK) return;
            ghosts.remove(key(serial, name));
        }
        live.compute(key(serial, name), (k, old) -> new Live(serial, name, grade(name), x, z,
                old == null ? now : old.firstSeen(), now));
    }

    /** Linha D: morreu. */
    public void died(long serial, String name) {
        live.remove(key(serial, name));
    }

    /**
     * Linha H (DLL 1.96.2): um membro parado perto de (x, z) não vê nenhum mob com este nome ali. Apaga os vivos com o
     * nome a até {@link #ABSENT_RANGE} (menos o que alguém acabou de mandar) e ignora o mesmo relato parado por
     * {@link #GHOST}: o objeto que ficou no cliente de alguém depois de morrer ou sair de perto.
     */
    public void absent(String name, int x, int z) {
        Instant now = clock.instant();
        live.entrySet().removeIf(e -> {
            Live l = e.getValue();
            if (!l.name().equals(name) || !l.lastSeen().plus(ABSENT_GRACE).isBefore(now)) return false;
            long dx = l.x() - x, dz = l.z() - z;
            if (dx * dx + dz * dz > (long) ABSENT_RANGE * ABSENT_RANGE) return false;
            ghosts.put(e.getKey(), new Ghost(l.x(), l.z(), now.plus(GHOST)));
            return true;
        });
    }

    private void sweep(Instant now) {
        live.values().removeIf(l -> l.lastSeen().plus(TTL).isBefore(now));
        ghosts.values().removeIf(g -> !now.isBefore(g.until()));
    }

    /**
     * Linhas para a DLL: {@code E x z grau segundosDesdeQueApareceu nome}, GR2+ e árvores, os mais raros primeiro.
     */
    public String lines() {
        Instant now = clock.instant();
        sweep(now);
        List<Live> shown = new ArrayList<>();
        for (Live l : live.values()) if (l.grade() >= MIN_GRADE_SHOWN) shown.add(l);
        shown.sort(Comparator.comparingInt(Live::grade).reversed().thenComparing(Live::firstSeen));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < shown.size() && i < MAX_LINES; i++) {
            Live l = shown.get(i);
            sb.append("E\t").append(l.x()).append('\t').append(l.z()).append('\t').append(l.grade()).append('\t')
              .append(Math.max(0, Duration.between(l.firstSeen(), now).toSeconds())).append('\t').append(l.name()).append('\n');
        }
        return sb.toString();
    }

    public record LiveView(String name, int grade, int x, int z, long ageSeconds) {}

    /** Para a página do site: todos os vivos (GR1 inclusive). */
    public List<LiveView> view() {
        Instant now = clock.instant();
        sweep(now);
        return live.values().stream()
                .sorted(Comparator.comparingInt(Live::grade).reversed().thenComparing(Live::firstSeen))
                .map(l -> new LiveView(l.name(), l.grade(), l.x(), l.z(), Duration.between(l.firstSeen(), now).toSeconds()))
                .toList();
    }

    void clear() { live.clear(); ghosts.clear(); }
}
