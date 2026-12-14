package com.guild.app.ally.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Vida dos PBs agora, só em memória. Quem alimenta: a nossa DLL (histórico de PB, linhas "P" a cada 10 s e "H" a cada
 * 2 s na 1.84.0+) e a DLL dos aliados (allyinfo). Só bosses da lista do histórico de PB ({@code pb_boss}). O Mapa
 * Geral mostra o boss no mapa com a vida e a lista "PBs agora".
 */
@Service
public class PbLiveService {
    /** Boss vivo some se ninguém o vê há esse tempo. */
    public static final Duration ALIVE_KEEP = Duration.ofSeconds(60);
    /** Boss morto continua na lista (como morto) por esse tempo. */
    public static final Duration DEAD_KEEP = Duration.ofMinutes(5);
    static final int MAX_BOSSES = 500;
    private static final Duration NAMES_TTL = Duration.ofSeconds(60);

    private final JdbcTemplate jdbc;
    Clock clock = Clock.systemUTC();

    public PbLiveService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** hp 0..100 (-1 = não leu); diedAt != null = morto. */
    public record Boss(String name, int map, long serial, int x, int z, int hp, Instant at, Instant diedAt) {}

    private final Map<String, Boss> bosses = new ConcurrentHashMap<>();
    private volatile Set<String> names;
    private volatile Instant namesAt = Instant.EPOCH;

    /** Nomes da lista de bosses (cache de 1 min). */
    public Set<String> bossNames() {
        Instant now = clock.instant();
        Set<String> current = names;
        if (current == null || Duration.between(namesAt, now).compareTo(NAMES_TTL) > 0) {
            current = Set.copyOf(jdbc.queryForList("SELECT name FROM pb_boss", String.class));
            names = current;
            namesAt = now;
        }
        return current;
    }

    /** A lista de bosses mudou no site: recarrega na próxima consulta. */
    public void namesChanged() { names = null; }

    /** Lista de bosses para a DLL dos aliados, em ordem. */
    public List<String> sortedBossNames() {
        return bossNames().stream().sorted().toList();
    }

    private static String key(int map, long serial, String name) { return map + ":" + serial + ":" + name; }

    /** Alguém viu o boss vivo. Aviso de "vivo" depois da morte (atrasado) é ignorado. */
    public void alive(int map, long serial, int x, int z, int hp, String name) {
        if (!bossNames().contains(name) || hp < -1 || hp > 100) return;
        String key = key(map, serial, name);
        Boss old = bosses.get(key);
        if (old != null && old.diedAt() != null) return;
        if (old == null && bosses.size() >= MAX_BOSSES) return;
        int keepHp = hp < 0 && old != null ? old.hp() : hp;
        bosses.put(key, new Boss(name, map, serial, x, z, keepHp, clock.instant(), null));
    }

    /** O jogo marcou a morte do boss perto de alguém. Só conta para quem já foi visto vivo. */
    public void died(int map, long serial, String name) {
        bosses.computeIfPresent(key(map, serial, name), (k, b) -> b.diedAt() != null ? b
            : new Boss(b.name(), b.map(), b.serial(), b.x(), b.z(), 0, b.at(), clock.instant()));
    }

    /**
     * Linhas do Mapa Geral (v=2): "P<TAB>nome<TAB>mapa,x,z<TAB>hp<TAB>idade<TAB>morto" (hp -1 = não leu; idade em s
     * desde a última vez visto vivo, ou desde a morte; morto 0/1).
     */
    public String overviewLines() {
        Instant now = clock.instant();
        var out = new StringBuilder();
        for (Boss b : bosses.values()) {
            boolean dead = b.diedAt() != null;
            long age = Duration.between(dead ? b.diedAt() : b.at(), now).toSeconds();
            if (age < 0 || age > (dead ? DEAD_KEEP : ALIVE_KEEP).toSeconds()) continue;
            out.append("P\t").append(b.name()).append('\t').append(b.map()).append(',').append(b.x()).append(',').append(b.z())
                .append('\t').append(b.hp()).append('\t').append(age).append('\t').append(dead ? 1 : 0).append('\n');
        }
        return out.toString();
    }

    @Scheduled(fixedDelay = 60_000)
    public void prune() {
        Instant now = clock.instant();
        bosses.values().removeIf(b -> b.diedAt() != null ? b.diedAt().isBefore(now.minus(DEAD_KEEP))
            : b.at().isBefore(now.minus(ALIVE_KEEP)));
    }
}
