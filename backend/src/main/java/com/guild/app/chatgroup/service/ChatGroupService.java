package com.guild.app.chatgroup.service;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Chat+ (DLL 1.68.0): chat em grupo. Uma volta da DLL a cada 2 s ({@link #exchange}) manda os comandos do jogador
 * e recebe os grupos dele, os membros (com online = DLL aberta nos últimos 15 s) e o que foi dito nos grupos.
 * <p>Comandos no corpo, um por linha (textos como os bytes do chat do jogo em Latin-1, igual ao /guild unificado):
 * <pre>
 * C TAB nome TAB prefixo TAB cor TAB nick,nick   cria (quem cria vira dono e membro; os nicks recebem convite)
 * I TAB grupo TAB nick                           convida (qualquer membro)
 * A TAB grupo                                    aceita o convite
 * L TAB grupo                                    sai (ou recusa o convite); o dono saindo passa o grupo adiante
 * K TAB grupo TAB nick                           tira alguém (só o dono)
 * M TAB grupo TAB texto                          mensagem (só membro)
 * </pre>
 * Resposta: o cursor na 1ª linha e depois
 * {@code G TAB id TAB nome TAB prefixo TAB cor TAB MEMBER|INVITED TAB dono},
 * {@code U TAB id TAB nick TAB MEMBER|INVITED TAB online TAB dono(0/1)}, {@code M TAB id TAB nick TAB texto} e
 * {@code S TAB id TAB aviso}. Só quem é membro aprovado do site ou está em algum grupo usa (403).
 * Criar grupo pede membro aprovado. As mensagens não vão para o banco nem para o servidor do jogo.
 */
@Service
public class ChatGroupService {
    public static final int MAX_MEMBERS = 8, MAX_GROUPS = 10, MAX_COMMANDS = 20, MAX_TEXT = 300, COLORS = 6;
    public static final Duration ONLINE = Duration.ofSeconds(15);
    private static final Pattern NICK = Pattern.compile("^[A-Za-z0-9_-]{2,16}$");
    private static final Pattern PREFIX = Pattern.compile("^[A-Za-z0-9]{1,8}$");
    private static final Pattern WRAP = Pattern.compile("[\\n ] {12}");

    private final MemberRepository members;
    private final JdbcTemplate jdbc;
    private final ChatGroupRelay relay;
    private final Map<String, Instant> seen = new ConcurrentHashMap<>();
    private Clock clock;
    /** Avisos do sistema ("X entrou no grupo") em inglês para os English Players; null nos testes = português. */
    @Autowired(required = false)
    com.guild.app.shout.service.GameLanguage language;

    @Autowired
    public ChatGroupService(MemberRepository members, JdbcTemplate jdbc) {
        this(members, jdbc, Clock.systemUTC());
    }

    ChatGroupService(MemberRepository members, JdbcTemplate jdbc, Clock clock) {
        this.members = members;
        this.jdbc = jdbc;
        this.clock = clock;
        this.relay = new ChatGroupRelay(clock);
    }

    record Group(long id, String name, String prefix, int color, String owner) {}
    record Seat(long group, String key, String display, String status) {}

    @Transactional
    public String exchange(String character, long after, String body) {
        String name = character == null ? "" : character.strip();
        if (!NICK.matcher(name).matches()) throw new AppException("Personagem inválido.", HttpStatus.FORBIDDEN);
        String key = name.toLowerCase(Locale.ROOT);
        boolean approved = approved(name);
        if (!approved && !inAnyGroup(key)) throw new AppException("Personagem sem conta aprovada.", HttpStatus.FORBIDDEN);
        seen.put(key, clock.instant());
        if (body != null && !body.isEmpty()) {
            int count = 0;
            for (String line : body.split("\n")) {
                if (count++ == MAX_COMMANDS) break;
                command(name, key, approved, line.replace("\r", "").split("\t", -1));
            }
        }
        return reply(key, after);
    }

    private void command(String name, String key, boolean approved, String[] f) {
        if (f.length == 0) return;
        switch (f[0]) {
            case "C" -> { if (f.length >= 5 && approved) create(name, key, f[1], f[2], f[3], f[4]); }
            case "I" -> { if (f.length >= 3) invite(name, key, id(f[1]), f[2]); }
            case "A" -> { if (f.length >= 2) accept(name, key, id(f[1])); }
            case "L" -> { if (f.length >= 2) leave(name, key, id(f[1])); }
            case "K" -> { if (f.length >= 3) kick(key, id(f[1]), f[2]); }
            case "M" -> { if (f.length >= 3) message(name, key, id(f[1]), f[2]); }
            default -> { }
        }
    }

    private static long id(String text) {
        try { return Long.parseLong(text.strip()); } catch (NumberFormatException e) { return -1; }
    }

    private void create(String name, String key, String groupName, String prefix, String color, String nicks) {
        String title = clean(groupName, 24);
        if (title.isEmpty() || !PREFIX.matcher(prefix).matches()) return;
        Integer owned = jdbc.queryForObject("SELECT count(*) FROM chat_group WHERE owner_name = ?", Integer.class, key);
        if (owned != null && owned >= MAX_GROUPS) return;
        int c = (int) Math.max(0, Math.min(COLORS - 1, id(color)));
        Long id = jdbc.queryForObject("INSERT INTO chat_group(name, prefix, color, owner_name) VALUES(?,?,?,?) RETURNING id",
            Long.class, title, prefix, c, key);
        if (id == null) return;
        jdbc.update("INSERT INTO chat_group_member(group_id, character_name, display_name, status, invited_by) VALUES(?,?,?,'MEMBER',?)",
            id, key, name, key);
        relay.add(id, "", name + " criou o grupo");
        for (String nick : nicks.split(",")) invite(name, key, id, nick);
    }

    private Optional<Seat> seat(long group, String key) {
        return jdbc.query("SELECT group_id, character_name, display_name, status FROM chat_group_member WHERE group_id = ? AND character_name = ?",
            (rs, i) -> new Seat(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), group, key).stream().findFirst();
    }

    private Optional<Group> group(long id) {
        return jdbc.query("SELECT id, name, prefix, color, owner_name FROM chat_group WHERE id = ?",
            (rs, i) -> new Group(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getString(5)), id).stream().findFirst();
    }

    private void invite(String name, String key, long group, String nick) {
        String who = nick == null ? "" : nick.strip();
        if (!NICK.matcher(who).matches()) return;
        if (seat(group, key).filter(s -> s.status().equals("MEMBER")).isEmpty()) return;
        Integer size = jdbc.queryForObject("SELECT count(*) FROM chat_group_member WHERE group_id = ?", Integer.class, group);
        if (size != null && size >= MAX_MEMBERS) { relay.add(group, "", "Grupo cheio (" + MAX_MEMBERS + ")"); return; }
        int added = jdbc.update("INSERT INTO chat_group_member(group_id, character_name, display_name, status, invited_by) "
            + "VALUES(?,?,?,'INVITED',?) ON CONFLICT DO NOTHING", group, who.toLowerCase(Locale.ROOT), who, key);
        if (added > 0) relay.add(group, "", "Convite enviado para " + who);
    }

    private void accept(String name, String key, long group) {
        if (jdbc.update("UPDATE chat_group_member SET status = 'MEMBER', display_name = ?, updated_at = now() "
            + "WHERE group_id = ? AND character_name = ? AND status = 'INVITED'", name, group, key) > 0)
            relay.add(group, "", name + " entrou no grupo");
    }

    private void leave(String name, String key, long group) {
        Optional<Seat> s = seat(group, key);
        if (s.isEmpty()) return;
        jdbc.update("DELETE FROM chat_group_member WHERE group_id = ? AND character_name = ?", group, key);
        if (s.get().status().equals("MEMBER")) relay.add(group, "", name + " saiu do grupo");
        Optional<Group> g = group(group);
        if (g.isEmpty() || !g.get().owner().equals(key)) return;
        // Dono saiu: passa para o membro mais antigo; sem membros, o grupo acaba.
        List<String> next = jdbc.queryForList("SELECT character_name FROM chat_group_member WHERE group_id = ? AND status = 'MEMBER' "
            + "ORDER BY updated_at, character_name LIMIT 1", String.class, group);
        if (next.isEmpty()) jdbc.update("DELETE FROM chat_group WHERE id = ?", group);
        else jdbc.update("UPDATE chat_group SET owner_name = ? WHERE id = ?", next.get(0), group);
    }

    private void kick(String key, long group, String nick) {
        Optional<Group> g = group(group);
        String who = nick == null ? "" : nick.strip().toLowerCase(Locale.ROOT);
        if (g.isEmpty() || !g.get().owner().equals(key) || who.equals(key)) return;
        Optional<Seat> s = seat(group, who);
        if (s.isEmpty()) return;
        jdbc.update("DELETE FROM chat_group_member WHERE group_id = ? AND character_name = ?", group, who);
        relay.add(group, "", s.get().display() + " foi removido do grupo");
    }

    private void message(String name, String key, long group, String text) {
        String t = clean(text, MAX_TEXT);
        if (t.isEmpty() || seat(group, key).filter(s -> s.status().equals("MEMBER")).isEmpty()) return;
        relay.add(group, name, t);
    }

    private String reply(String key, long after) {
        List<Seat> mine = jdbc.query("SELECT group_id, character_name, display_name, status FROM chat_group_member WHERE character_name = ?",
            (rs, i) -> new Seat(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), key);
        Set<Long> joined = new HashSet<>();
        StringBuilder out = new StringBuilder();
        StringBuilder rest = new StringBuilder();
        Instant now = clock.instant();
        for (Seat s : mine) {
            Optional<Group> g = group(s.group());
            if (g.isEmpty()) continue;
            Group group = g.get();
            rest.append("G\t").append(group.id()).append('\t').append(group.name()).append('\t').append(group.prefix()).append('\t')
                .append(group.color()).append('\t').append(s.status()).append('\t').append(group.owner()).append('\n');
            if (!s.status().equals("MEMBER")) continue;
            joined.add(group.id());
            for (Seat m : jdbc.query("SELECT group_id, character_name, display_name, status FROM chat_group_member WHERE group_id = ? "
                    + "ORDER BY status DESC, display_name",
                    (rs, i) -> new Seat(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), group.id())) {
                Instant last = seen.get(m.key());
                boolean online = last != null && !last.plus(ONLINE).isBefore(now);
                rest.append("U\t").append(group.id()).append('\t').append(m.display()).append('\t').append(m.status()).append('\t')
                    .append(online ? 1 : 0).append('\t').append(m.key().equals(group.owner()) ? 1 : 0).append('\n');
            }
        }
        var batch = relay.since(joined, after);
        out.append(batch.cursor()).append('\n').append(rest);
        for (var m : batch.messages())
            out.append(m.speaker().isEmpty() ? "S\t" + m.group() + "\t" + system(key, m.text()) : "M\t" + m.group() + "\t" + m.speaker() + "\t" + m.text())
               .append('\n');
        return out.toString();
    }

    private String system(String key, String text) {
        return language == null ? text : language.text(key, text);
    }

    private boolean approved(String name) {
        return members.findByGameCharacter(name).stream().anyMatch(ChatGroupService::eligible);
    }

    private boolean inAnyGroup(String key) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM chat_group_member WHERE character_name = ?", Integer.class, key);
        return n != null && n > 0;
    }

    static String clean(String text, int max) {
        String out = WRAP.matcher(text == null ? "" : text).replaceAll("").replaceAll("\\p{Cntrl}", " ").strip();
        return out.length() > max ? out.substring(0, max) : out;
    }

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null;
    }
}
