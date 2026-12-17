package com.guild.app.ally.service;

import com.guild.app.common.exception.AppException;
import com.guild.app.pbstatus.PbStatusService;
import com.guild.app.raid.service.MapOverviewService;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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
 * <p>
 * Cerberus 1.90.0 / allyinfo 1.4.0: a vida só vem de quem está com o boss selecionado (o jogo só atualiza a do alvo);
 * vivo sem estar selecionado vem com vida 0 e "selecionado 0" e é só presença (o boss está lá, vivo; a vida fica a
 * última lida). A morte também vem do aviso do chat ("D", ver {@link #death}). Com v=2 a linha L tem a idade da vida.
 */
@Service
public class BossHpService {
    /**
     * A ultima informacao dos jogadores vale ate alguem ver outra (vivo, vida lida, morto ou o aviso do chat): fica 24 h.
     * A kbase nao muda o estado; so entra na DLL quando ninguem viu o PB.
     */
    static final long ALIVE_KEEP_MS = 24 * 3600_000L, DEAD_KEEP_MS = 24 * 3600_000L, PRIMARY_MS = 1000, STALE_ALIVE_MS = 10_000;
    static final int FAST_MS = 250, SLOW_MS = 1500, MAX_LINES = 60, MAX_BOSSES = 500;
    private static final Pattern CODE = Pattern.compile("[0-9A-Fa-f]{1,8}");

    record Boss(String code, int serial, int map, int x, int z, long hp, long maxHp, boolean dead, long at, long diedAt,
                String name, String primary, long primaryAt, long hpAt) {}

    private final Map<String, Boss> bosses = new ConcurrentHashMap<>();
    private final MapOverviewService overview;
    private final PbStatusService kbase;
    public Clock clock = Clock.systemUTC();  // publico para os testes (outro pacote)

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
        if (f.length == 5 && f[0].equals("D")) { death(f, now); return false; }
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
        // A vida so vale de quem esta com o boss selecionado (o jogo so atualiza a do alvo); vivo sem isso e presenca:
        // o boss esta la, vivo, e a vida fica a ultima lida.
        boolean hpReading = !dead && targeted && hp > 0;
        String name = cleanName(f[9]);
        String code = f[1].toUpperCase();
        String key = code + ":" + map;
        boolean[] primary = {false};
        bosses.compute(key, (k, old) -> {
            if (old == null && bosses.size() >= MAX_BOSSES) return null;
            // Leitura atrasada de "vivo" logo depois da morte (outro cliente ainda não viu cair, ou o aviso do chat
            // chegou antes): fica a morte.
            if (old != null && old.dead() && !dead && now - old.diedAt() < STALE_ALIVE_MS) return old;
            // "Morto" de DLL antiga (10 colunas: vida 0 = morto, e boss que ninguem ali selecionou tem vida 0): nao vale.
            if (dead && f.length == 10) return old;
            boolean same = old != null && old.serial() == serial;
            String owner = old == null ? "" : old.primary();
            long ownerAt = old == null ? 0 : old.primaryAt();
            if (hpReading && (owner.equals(reporter) || now - ownerAt > PRIMARY_MS)) {
                owner = reporter; ownerAt = now; primary[0] = true;
            }
            long newHp, hpAt;
            if (dead || hpReading) { newHp = dead ? 0 : hp; hpAt = now; }
            else if (same && !old.dead()) { newHp = old.hp(); hpAt = old.hpAt(); }
            else { newHp = 0; hpAt = 0; }  // renasceu ou nunca lido: vida desconhecida
            long diedAt = dead ? (old != null && old.dead() ? old.diedAt() : now) : 0;
            return new Boss(code, serial, map, x, z, newHp, maxHp, dead, now, diedAt,
                    name.isEmpty() && old != null ? old.name() : name, owner, ownerAt, hpAt);
        });
        return primary[0];
    }

    /**
     * Morte pelo aviso do chat (Cerberus 1.90.0 / allyinfo 1.4.0), que todo o servidor ve:
     * "D TAB código TAB mapas do grupo (53,13) TAB hp máximo TAB nome". Marca morto o boss em cada mapa do grupo; sem
     * nenhum, guarda a morte sem posição (serial -1) no primeiro.
     */
    private void death(String[] f, long now) {
        if (!CODE.matcher(f[1]).matches()) return;
        String code = f[1].toUpperCase();
        long maxHp;
        List<Integer> maps = new ArrayList<>();
        try {
            maxHp = Long.parseLong(f[3]);
            for (String m : f[2].split(",", -1)) maps.add(Integer.parseInt(m));
        } catch (NumberFormatException e) {
            return;
        }
        if (maxHp <= 0 || maxHp > 2_000_000_000L || maps.isEmpty() || maps.size() > 4) return;
        if (maps.stream().anyMatch(m -> m < 0 || m > 999)) return;
        String name = cleanName(f[4]);
        boolean any = false;
        for (int map : maps) {
            Boss b = bosses.computeIfPresent(code + ":" + map, (k, old) -> old.dead() ? old
                : new Boss(old.code(), old.serial(), old.map(), old.x(), old.z(), 0, old.maxHp(), true, now, now,
                           old.name(), old.primary(), old.primaryAt(), now));
            any |= b != null;
        }
        if (!any && bosses.size() < MAX_BOSSES)
            bosses.putIfAbsent(code + ":" + maps.get(0), new Boss(code, -1, maps.get(0), 0, 0, 0, maxHp, true, now, now,
                                                                 name, "", 0, now));
    }

    private static String cleanName(String s) {
        return s.length() > 40 || !s.chars().allMatch(c -> c >= 0x20 && c < 0x7F) ? "" : s;
    }

    /** Para quem vê o Mapa Geral; 403 se não pode. */
    public String forGame(String character, Long since) {
        return forGame(character, since, false, 1);
    }

    /**
     * pinsOnly: so os PBs fixados na tela pedem (DLL 1.89.0); nao conta como World Map aberto, a kbase nao e lida por isso.
     * version 2 (DLL 1.90.0): mais uma coluna, ms desde a ultima vida lida (-1 = ninguem leu), e as mortes sem posição
     * (serial -1). As DLLs antigas recebem 11 colunas; vivo sem vida lida vai com a barra cheia.
     */
    public String forGame(String character, Long since, boolean pinsOnly, int version) {
        if (!overview.canView(character)) throw new AppException("Sem acesso ao Mapa Geral.", HttpStatus.FORBIDDEN);
        long now = clock.millis();
        if (!pinsOnly) kbase.worldMapOpen();  // so com o World Map aberto as DLLs leem a kbase (1 por segundo no total)
        var out = new StringBuilder(kbase.kbase(since));
        boolean v2 = version >= 2;
        for (Boss b : bosses.values()) {
            if (expired(b, now) || (!v2 && b.serial() < 0)) continue;
            boolean known = b.dead() || b.hpAt() > 0;
            long shownHp = known || v2 ? b.hp() : b.maxHp();
            out.append("L\t").append(b.code()).append('\t').append(b.serial()).append('\t').append(b.map()).append('\t')
               .append(b.x()).append('\t').append(b.z()).append('\t').append(shownHp).append('\t').append(b.maxHp()).append('\t')
               .append(b.dead() ? 1 : 0).append('\t').append(Math.max(0, now - (b.dead() ? b.diedAt() : b.at()))).append('\t')
               .append(b.name());
            if (v2) out.append('\t').append(known ? Math.max(0, now - b.hpAt()) : -1);
            out.append('\n');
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
