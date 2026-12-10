package com.guild.app.guildchat.service;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.roster.MemberRosterService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * /guild unificado entre as guilds da lista "Guilds aliadas" (Admin → DLL). O servidor do jogo tem um chat por
 * guild; a DLL (1.67.0+) de cada membro manda o que ele mesmo escreveu no /guild e mostra no chat nativo, como
 * mensagem de guild, o que os membros das outras guilds da lista escreveram. Nada vai ao servidor do jogo.
 * Só membro aprovado manda e recebe: alguém de uma guild aliada sem conta no site não vê nada.
 * Cada volta também guarda a guild do jogo do personagem (member_game_guild), usada pelo Buddy &gt; Guild unificado
 * ({@link #roster}): a DLL põe na lista nativa os membros das outras guilds, com online e local do site.
 */
@Service
public class GuildChatService {
    public static final int MAX_LINES = 10, MAX_TEXT = 300, MAX_SPEAKER = 40, MAX_GUILD = 16;
    /** "[4Knot]Nome": o título que o jogo põe antes do nome é opcional; o nome tem que ser o do personagem. */
    private static final Pattern SPEAKER = Pattern.compile("^(\\[[^\\]\\t]{1,20}])?([A-Za-z0-9_-]{2,16})$");

    private final MemberRepository members;
    private final EnemyRadarService radar;
    private final MemberRosterService roster;
    private final JdbcTemplate jdbc;
    private final GuildChatRelay relay;
    /** Última guild gravada por personagem (minúsculo): só grava no banco quando muda. */
    private final Map<String, String> knownGuild = new ConcurrentHashMap<>();

    @Autowired
    public GuildChatService(MemberRepository members, EnemyRadarService radar, MemberRosterService roster, JdbcTemplate jdbc) {
        this(members, radar, roster, jdbc, new GuildChatRelay(Clock.systemUTC()));
    }

    GuildChatService(MemberRepository members, EnemyRadarService radar, MemberRosterService roster, JdbcTemplate jdbc,
                     GuildChatRelay relay) {
        this.members = members;
        this.radar = radar;
        this.roster = roster;
        this.jdbc = jdbc;
        this.relay = relay;
    }

    /** Nome do personagem de membro aprovado (403 se não) e a guild dele na lista unificada (404 se não). */
    private String[] check(String character, String guild) {
        String name = character == null ? "" : character.strip();
        if (name.isEmpty() || name.length() > 32 || members.findByGameCharacter(name).stream().noneMatch(GuildChatService::eligible))
            throw new AppException("Personagem sem conta aprovada.", HttpStatus.FORBIDDEN);
        String own = guild == null ? "" : guild.strip();
        List<String> guilds = radar.allyNames();
        if (own.isEmpty() || own.length() > MAX_GUILD || !guilds.contains(own) || guilds.size() < 2)
            throw new AppException("Guild fora do chat unificado.", HttpStatus.NOT_FOUND);
        String key = name.toLowerCase(Locale.ROOT);
        if (!own.equals(knownGuild.get(key))) {
            jdbc.update("INSERT INTO member_game_guild(character_name, guild_name, updated_at) VALUES(?, ?, now()) "
                + "ON CONFLICT (character_name) DO UPDATE SET guild_name = EXCLUDED.guild_name, updated_at = now()", key, own);
            knownGuild.put(key, own);
        }
        return new String[] {name, own};
    }

    /** Lista nativa do Buddy &gt; Guild de uma guild, como a DLL 1.67.1+ de um membro dela mandou por último. */
    private record Snapshot(Instant at, String lines) {}
    private final Map<String, Snapshot> snapshots = new ConcurrentHashMap<>();
    /** Lista nativa mais velha que isso (ninguém da guild com a DLL aberta) cai para os dados do site. */
    public static final Duration SNAPSHOT_FRESH = Duration.ofMinutes(5);
    public static final int MAX_ROSTER = 120;
    private static final Pattern NICK = Pattern.compile("^[A-Za-z0-9_-]{2,16}$");
    private Clock clock = Clock.systemUTC();

    /** Testes: relógio fixo. */
    void useClock(Clock value) { clock = value; }

    /**
     * Buddy &gt; Guild unificado: membros das OUTRAS guilds da lista, "nick TAB online(0/1) TAB local" por linha
     * (local vazio offline). Mesmos 403/404 do {@link #exchange}.
     * <p>{@code nativeList} (DLL 1.67.1+): a lista do Buddy &gt; Guild do próprio jogo de quem chama, no mesmo formato;
     * vira a lista daquela guild para os outros (todos os membros, com ou sem conta no site, online e local do jogo).
     * Guild sem lista nativa recente usa os membros aprovados do site cuja DLL informou essa guild.
     */
    @Transactional
    public String roster(String character, String guild, String nativeList) {
        String own = check(character, guild)[1];
        Instant now = clock.instant();
        if (nativeList != null && !nativeList.isBlank()) {
            String lines = parseNative(nativeList);
            if (!lines.isEmpty()) snapshots.put(own, new Snapshot(now, lines));
        }
        List<String> guilds = radar.allyNames();
        StringBuilder out = new StringBuilder();
        List<String> fallback = new java.util.ArrayList<>();
        for (String g : guilds) {
            if (g.equals(own)) continue;
            Snapshot s = snapshots.get(g);
            if (s != null && s.at().plus(SNAPSHOT_FRESH).isAfter(now)) out.append(s.lines());
            else fallback.add(g);
        }
        if (fallback.isEmpty()) return out.toString();
        Map<String, String> guildOf = new HashMap<>();
        jdbc.query("SELECT character_name, guild_name FROM member_game_guild",
            rs -> { guildOf.put(rs.getString(1), rs.getString(2)); });
        for (MemberRosterService.Row row : roster.rows()) {
            String g = guildOf.get(row.nick().toLowerCase(Locale.ROOT));
            if (g == null || !fallback.contains(g)) continue;
            String place = row.online() ? (row.region() != null && !row.region().isBlank() ? row.region() : row.map()) : null;
            out.append(clean(row.nick())).append('\t').append(row.online() ? 1 : 0).append('\t')
               .append(place == null ? "" : clean(place)).append('\n');
        }
        return out.toString();
    }

    public String roster(String character, String guild) { return roster(character, guild, null); }

    /** Linhas válidas da lista nativa (nick do RF, 0/1, local até 63), sem repetir nick; até {@link #MAX_ROSTER}. */
    static String parseNative(String body) {
        StringBuilder out = new StringBuilder();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String line : body.split("\n")) {
            if (seen.size() == MAX_ROSTER) break;
            String[] f = line.replace("\r", "").split("\t", -1);
            if (f.length != 3 || !NICK.matcher(f[0]).matches() || !(f[1].equals("0") || f[1].equals("1"))) continue;
            if (!seen.add(f[0].toLowerCase(Locale.ROOT))) continue;
            String place = f[1].equals("1") ? clean(f[2]) : "";
            if (place.length() > 63) place = place.substring(0, 63);
            out.append(f[0]).append('\t').append(f[1]).append('\t').append(place).append('\n');
        }
        return out.toString();
    }

    /**
     * Uma volta da DLL: guarda as mensagens do corpo ("falante TAB texto" por linha) e devolve "cursor" na primeira
     * linha e depois "falante TAB texto" das outras guilds. 403 = personagem sem conta aprovada; 404 = a guild do
     * personagem não está na lista (ou a lista não tem outra guild), e a DLL pergunta de novo só daqui a 1 min.
     */
    public String exchange(String character, String guild, long after, String body) {
        String[] who = check(character, guild);
        String name = who[0], own = who[1];
        if (body != null && !body.isEmpty()) {
            int count = 0;
            for (String line : body.split("\n")) {
                if (count == MAX_LINES) break;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String speaker = line.substring(0, tab);
                String text = clean(line.substring(tab + 1));
                var m = SPEAKER.matcher(speaker);
                if (speaker.length() > MAX_SPEAKER || !m.matches() || !m.group(2).equalsIgnoreCase(name) || text.isEmpty()) continue;
                relay.add(own, speaker, text);
                count++;
            }
        }
        var batch = relay.since(own, after);
        StringBuilder out = new StringBuilder().append(batch.cursor()).append('\n');
        for (var m : batch.messages()) out.append(m.speaker()).append('\t').append(m.text()).append('\n');
        return out.toString();
    }

    // A quebra de linha do chat do jogo fica no texto como LF + 12 espaços; a DLL 1.67.0/1.67.1 manda isso como 13
    // espaços ("chegue             i aqui") e o chat de quem recebe quebra em outro lugar, com o buraco no meio.
    private static final Pattern GAME_WRAP = Pattern.compile("[\\n ] {12}");

    public static String clean(String text) {
        String out = GAME_WRAP.matcher(text).replaceAll("").replaceAll("\\p{Cntrl}", " ").strip();
        return out.length() > MAX_TEXT ? out.substring(0, MAX_TEXT) : out;
    }

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null;
    }
}
