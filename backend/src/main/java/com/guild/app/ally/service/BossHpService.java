package com.guild.app.ally.service;

import com.guild.app.common.exception.AppException;
import com.guild.app.pbstatus.PbStatusService;
import com.guild.app.raid.service.MapOverviewService;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Vida dos PBs em tempo real para o Mapa Geral (Cerberus 1.85.0 e allyinfo 1.0.1). Tudo em memória, sem banco: a
 * resposta tem que sair em milissegundos, porque a meta é menos de 1 s entre o golpe no boss e a barra na tela de quem
 * olha.
 * <p>
 * Quem está perto de um PB (membro ou aliado, vivo ou morto) manda, sempre que a vida muda:
 * {@code POST /api/pb-live/game?character=} com uma linha por boss
 * "R TAB código TAB serial TAB mapa TAB x TAB z TAB hp TAB hp máximo TAB morto 0/1 TAB nome". O código é o do
 * character.edf (o mesmo da kbase, em hexadecimal). A resposta "I TAB ms" diz quando mandar de novo: um só
 * personagem por boss manda rápido (250 ms); os outros ficam de reserva (1,5 s) e assumem se ele parar.
 * <p>
 * Quem vê (Líder/Admin ou a lista do Admin) pergunta a cada ~300 ms:
 * {@code GET /api/pb-live/game?character=&since=} e recebe o status da kbase (as mesmas linhas S/M/B de
 * {@link PbStatusService#forGame}, só quando mudou) e, por boss lido,
 * "L TAB código TAB serial TAB mapa TAB x TAB z TAB hp TAB hp máximo TAB morto 0/1 TAB ms desde a leitura TAB nome".
 */
@Service
public class BossHpService {
    static final long ALIVE_KEEP_MS = 60_000, DEAD_KEEP_MS = 5 * 60_000, PRIMARY_MS = 1000, STALE_ALIVE_MS = 10_000;
    /**
     * Leitura de quem esta com o boss selecionado vale mais que a dos outros por esse tempo: o jogo so atualiza a vida do
     * alvo (conferido no jogo em 17/12/2026); nos outros fica a ultima lida. Cerberus 1.88.4 / allyinfo 1.2.5 so mandam
     * vivo com o boss selecionado; as anteriores mandam todos.
     */
    static final long TARGET_FRESH_MS = 15_000;
    static final int FAST_MS = 250, SLOW_MS = 1500, MAX_LINES = 60, MAX_BOSSES = 500;
    private static final Pattern CODE = Pattern.compile("[0-9A-Fa-f]{1,8}");

    record Boss(String code, int serial, int map, int x, int z, long hp, long maxHp, boolean dead, long at, long diedAt,
                String name, String primary, long primaryAt, long targetAt) {}

    private final Map<String, Boss> bosses = new ConcurrentHashMap<>();
    private final MapOverviewService overview;
    private final PbStatusService kbase;
    Clock clock = Clock.systemUTC();

    public BossHpService(MapOverviewService overview, PbStatusService kbase) {
        this.overview = overview;
        this.kbase = kbase;
    }

    /** Envio de quem está perto. Linhas ruins são ignoradas; nunca falha (a DLL só quer o próximo intervalo). */
    public String report(String character, String body) {
        String reporter = character == null || character.isBlank() || character.length() > 32 ? "?" : character.strip();
        long now = clock.millis();
        boolean fast = false;
        if (body != null) {
            int lines = 0;
            for (String line : body.split("\n")) {
                if (++lines > MAX_LINES) break;
                fast |= accept(line.strip(), reporter, now);
            }
        }
        return "I\t" + (fast ? FAST_MS : SLOW_MS) + "\n";
    }

    /** true = este personagem é quem manda rápido para este boss. */
    private boolean accept(String line, String reporter, long now) {
        String[] f = line.split("\t", -1);
        // 11a coluna (Cerberus 1.86.3 / allyinfo 1.2.3): 1 = quem mandou esta com o boss selecionado.
        if ((f.length != 10 && f.length != 11) || !f[0].equals("R") || !CODE.matcher(f[1]).matches()) return false;
        int serial, map, x, z;
        long hp, maxHp;
        try {
            serial = Integer.parseInt(f[2]);
            map = Integer.parseInt(f[3]);
            x = Integer.parseInt(f[4]);
            z = Integer.parseInt(f[5]);
            hp = Long.parseLong(f[6]);
            maxHp = Long.parseLong(f[7]);
        } catch (NumberFormatException e) {
            return false;
        }
        if (serial < 0 || map < 0 || map > 999 || Math.abs(x) > 100_000 || Math.abs(z) > 100_000) return false;
        if (maxHp <= 0 || maxHp > 2_000_000_000L || hp < 0 || hp > maxHp) return false;
        if (!f[8].equals("0") && !f[8].equals("1")) return false;
        boolean dead = f[8].equals("1");
        boolean targeted = f.length == 11 && f[10].equals("1");
        String name = f[9].length() > 40 || !f[9].chars().allMatch(c -> c >= 0x20 && c < 0x7F) ? "" : f[9];
        String code = f[1].toUpperCase();
        String key = code + ":" + map;
        boolean[] primary = {false};
        bosses.compute(key, (k, old) -> {
            if (old == null && bosses.size() >= MAX_BOSSES) return null;
            boolean same = old != null && old.serial() == serial;
            // Leitura atrasada de "vivo" logo depois da morte (outro cliente ainda não viu cair): fica a morte.
            if (same && old.dead() && !dead && now - old.diedAt() < STALE_ALIVE_MS) return old;
            // "Morto" de DLL antiga (10 colunas: vida 0 = morto, e boss que ninguem ali selecionou tem vida 0): nao vale.
            // A morte dessas vem da kbase.
            if (dead && f.length == 10) return old;
            // Vida de quem nao esta com o boss selecionado pode estar parada: vale a de quem esta, enquanto chega.
            boolean targetFresh = same && !old.dead() && now - old.targetAt() < TARGET_FRESH_MS;
            if (targetFresh && !targeted && !dead) {
                if (old.primary().equals(reporter)) primary[0] = true;
                return old;
            }
            String owner = old == null ? reporter : old.primary();
            long ownerAt = old == null ? now : old.primaryAt();
            if (owner.equals(reporter) || now - ownerAt > PRIMARY_MS || (targeted && !targetFresh)) {
                owner = reporter; ownerAt = now; primary[0] = true;
            }
            long diedAt = dead ? (same && old.dead() ? old.diedAt() : now) : 0;
            return new Boss(code, serial, map, x, z, dead ? 0 : hp, maxHp, dead, now, diedAt,
                    name.isEmpty() && old != null ? old.name() : name, owner, ownerAt,
                    targeted ? now : same ? old.targetAt() : 0);
        });
        return primary[0];
    }

    /** Para quem vê o Mapa Geral; 403 se não pode. */
    public String forGame(String character, Long since) {
        return forGame(character, since, false);
    }

    /** pinsOnly: so os PBs fixados na tela pedem (DLL 1.89.0); nao conta como World Map aberto, a kbase nao e lida por isso. */
    public String forGame(String character, Long since, boolean pinsOnly) {
        if (!overview.canView(character)) throw new AppException("Sem acesso ao Mapa Geral.", HttpStatus.FORBIDDEN);
        long now = clock.millis();
        if (!pinsOnly) kbase.worldMapOpen();  // so com o World Map aberto as DLLs leem a kbase (1 por segundo no total)
        var out = new StringBuilder(kbase.kbase(since));
        for (Boss b : bosses.values()) {
            if (expired(b, now)) continue;
            out.append("L\t").append(b.code()).append('\t').append(b.serial()).append('\t').append(b.map()).append('\t')
               .append(b.x()).append('\t').append(b.z()).append('\t').append(b.hp()).append('\t').append(b.maxHp()).append('\t')
               .append(b.dead() ? 1 : 0).append('\t').append(Math.max(0, now - (b.dead() ? b.diedAt() : b.at()))).append('\t')
               .append(b.name()).append('\n');
        }
        return out.toString();
    }

    private static boolean expired(Boss b, long now) {
        return b.dead() ? now - b.diedAt() > DEAD_KEEP_MS : now - b.at() > ALIVE_KEEP_MS;
    }

    @Scheduled(fixedDelay = 10_000)
    void prune() {
        long now = clock.millis();
        bosses.values().removeIf(b -> expired(b, now));
    }
}
