package com.guild.app.party.service;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.PartyKind;
import com.guild.app.common.enums.PartyMap;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.party.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Party do site dentro do jogo (DLL 2.10.0). As regras são as do {@link PartyService}; aqui fica só o que muda por vir
 * da DLL: o membro é achado pelo nome do personagem (sem login). Por isso as ações valem apenas para o próprio membro
 * e, na PT dele, para o líder dela: o cargo de Administrador/Líder da guild NÃO vale por aqui. A exceção é a PT vazia
 * (2.10.1), que Administrador/Líder cria e apaga enquanto não tem ninguém, e pôr gente da fila em qualquer PT com vaga
 * (2.10.2). Remover, trocar o líder e dissolver PT com gente continuam só com o líder dela.
 */
@Service
@RequiredArgsConstructor
public class PartyGameService {
    /** Toda janela aberta consulta a cada poucos segundos; o quadro é igual para todos. */
    static final Duration CACHE = Duration.ofSeconds(2);

    private final PartyService parties;
    private final PartyGameInviteService gameInvites;
    private final PartyDiscordCallService discordCalls;
    private final MemberRepository members;
    private final JdbcTemplate jdbc;
    private volatile Cached cached;
    Clock clock = Clock.systemUTC();

    private record Cached(PartyBoardSnapshot board, Instant at) {}
    private record Mine(long partyId, boolean leader) {}
    private record Card(long id, String kind, long partyId, String partyKind, String map, String spot, String nick,
                        String className, int level) {}

    /** Quadro inteiro em texto (ver {@link #write}). */
    public String board(String character) {
        Member me = member(character);
        Cached c = cached;
        Instant now = clock.instant();
        if (c == null || now.isBefore(c.at()) || !now.isBefore(c.at().plus(CACHE)))
            cached = c = new Cached(parties.getPublicSnapshot(), now);
        return write(me, c.board());
    }

    /** Só os pedidos e convites que este membro pode responder; vazio = nenhum (a DLL consulta com a janela fechada). */
    public String cards(String character) {
        return cardLines(member(character).getId());
    }

    public String act(String character, String action, Long id, Long target, String kind, String map, String spot) {
        Member me = member(character);
        MemberPrincipal actor = new MemberPrincipal(me);
        switch (action) {
            case "queue" -> parties.upsertLfg(new UpsertLfgRequest(null, kind(kind)), actor);
            case "unqueue" -> parties.leaveLfg(actor);
            case "create" -> parties.createParty(new CreatePartyRequest(map(map), spot(spot), kind(kind)), actor);
            case "create-empty" -> { organizer(me); parties.createEmptyParty(new CreatePartyRequest(map(map), spot(spot), kind(kind)), actor); }
            case "fill" -> {
                if (!organizes(me)) throw new AppException("Sem permissão para adicionar membros nesta PT", HttpStatus.FORBIDDEN);
                parties.moveMember(need(id), new MovePartyMemberRequest(need(target), null), actor);
            }
            case "drop-empty" -> parties.disband(empty(me, need(id)), actor);
            case "join" -> parties.requestJoin(need(id), actor);
            case "accept" -> { ownCard(me, need(id)); parties.acceptPending(id, actor); }
            case "reject" -> { ownCard(me, need(id)); parties.rejectPending(id, actor); }
            case "leave" -> parties.leave(mine(me).partyId(), actor);
            case "afk" -> { mine(me); parties.setAfk(me.getId(), new PartyAfkRequest(need(id) == 1), actor); }
            case "kick" -> parties.kickMember(leading(me), new KickMemberRequest(need(id)), actor);
            case "leader" -> parties.transferLeader(leading(me), new TransferPartyLeaderRequest(need(id)), actor);
            case "pull" -> parties.moveMember(leading(me), new MovePartyMemberRequest(need(id), null), actor);
            case "disband" -> parties.disband(leading(me), actor);
            case "call" -> gameInvites.start(leading(me), actor);
            case "discord" -> discordCalls.start(leading(me), actor);
            default -> throw new AppException("Ação inválida.", HttpStatus.NOT_FOUND);
        }
        // Depois do commit: a resposta já traz o resultado, para todos.
        PartyBoardSnapshot fresh = parties.getPublicSnapshot();
        cached = new Cached(fresh, clock.instant());
        return write(me, fresh);
    }

    // ---- quem é e o que pode ----

    /** Conta aprovada do personagem; com o nick em mais de uma conta, a que está em PT ou na fila. */
    private Member member(String character) {
        String nick = character == null ? "" : character.strip();
        List<Member> found = nick.isEmpty() || nick.length() > 32 ? List.of()
            : members.findByGameCharacter(nick).stream().filter(PartyGameService::eligible).toList();
        if (found.isEmpty()) throw new AppException("Personagem sem conta aprovada no site.", HttpStatus.FORBIDDEN);
        if (found.size() == 1) return found.getFirst();
        return found.stream().filter(m -> Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM party_member WHERE member_id=?) OR EXISTS(SELECT 1 FROM party_lfg WHERE member_id=?)
                """, Boolean.class, m.getId(), m.getId())))
            .findFirst().orElse(found.getFirst());
    }

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.isProfileComplete() && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }

    private Mine mine(Member me) {
        return find(me).orElseThrow(() -> new AppException("Você não está em uma PT.", HttpStatus.BAD_REQUEST));
    }

    private Optional<Mine> find(Member me) {
        return jdbc.query("""
            SELECT p.id, p.leader_id FROM party_member pm JOIN party p ON p.id=pm.party_id WHERE pm.member_id=?
            """, (r, n) -> new Mine(r.getLong(1), r.getLong(2) == me.getId()), me.getId()).stream().findFirst();
    }

    /** A PT que o membro lidera. */
    private long leading(Member me) {
        Mine mine = mine(me);
        if (!mine.leader()) throw new AppException("Apenas o líder da PT pode fazer isso.", HttpStatus.FORBIDDEN);
        return mine.partyId();
    }

    private static boolean organizes(Member me) { return me.getRole().isAtLeast(Role.ADMINISTRADOR); }

    private static void organizer(Member me) {
        if (!organizes(me)) throw new AppException("Apenas líder ou administradores podem criar PT vazia", HttpStatus.FORBIDDEN);
    }

    /** Uma PT que ainda não tem ninguém; com gente, só o líder dela mexe. */
    private long empty(Member me, long party) {
        organizer(me);
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM party p WHERE p.id=? AND p.leader_id IS NULL
                              AND NOT EXISTS(SELECT 1 FROM party_member pm WHERE pm.party_id=p.id))
                """, Boolean.class, party)))
            throw new AppException("Esta PT não está mais vazia.", HttpStatus.CONFLICT);
        return party;
    }

    /** O cartão precisa ser um dos que este membro vê: convite para ele ou pedido para a PT que lidera. */
    private void ownCard(Member me, long id) {
        if (findCards(me.getId()).stream().noneMatch(c -> c.id() == id))
            throw new AppException("Este pedido não existe mais.", HttpStatus.NOT_FOUND);
    }

    private static long need(Long id) {
        if (id == null) throw new AppException("Requisição inválida.", HttpStatus.BAD_REQUEST);
        return id;
    }

    private static PartyKind kind(String kind) {
        if ("BD".equals(kind)) return PartyKind.BD;
        if ("EXP".equals(kind)) return PartyKind.EXP;
        throw new AppException("Tipo inválido.", HttpStatus.BAD_REQUEST);
    }

    private static PartyMap map(String map) {
        try {
            return PartyMap.valueOf(map == null ? "" : map.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AppException("Mapa inválido.", HttpStatus.BAD_REQUEST);
        }
    }

    private static String spot(String spot) {
        String text = clean(spot);
        if (text.length() > 60) throw new AppException("O local deve ter no máximo 60 caracteres.", HttpStatus.BAD_REQUEST);
        return text.isEmpty() ? null : text;
    }

    // ---- texto para a DLL ----

    /**
     * Um registro por linha, campos separados por TAB; tempos em segundos Unix e booleanos 0/1:
     * "P eu fila-de-Exp-aberta agora cria-PT-vazia"; "T id tipo número mapa local pedi-entrada" seguida dos integrantes
     * "M id nick classe nível desde afk líder"; "Q id tipo nick classe nível desde afk" na ordem da fila; e os cartões
     * "C id REQUEST|INVITE pt tipo mapa local nick classe nível".
     */
    private String write(Member member, PartyBoardSnapshot board) {
        long me = member.getId();
        List<Long> requested = jdbc.queryForList("""
            SELECT party_id FROM party_pending WHERE initiator_id=? AND kind='JOIN_REQUEST' AND status='PENDING'
            """, Long.class, me);
        StringBuilder out = new StringBuilder();
        line(out, "P", me, bit(board.queueAccess().open()), clock.instant().getEpochSecond(), bit(organizes(member)));
        for (PartySummary t : board.parties()) {
            line(out, "T", t.id(), t.kind(), t.number(), t.map(), t.spot(), bit(requested.contains(t.id())));
            for (PartyMemberSummary m : t.members())
                line(out, "M", m.id(), m.nickname(), m.className(), m.level(), epoch(m.joinedAt()), bit(m.afkUntil() != null), bit(m.leader()));
        }
        for (PartyLfgEntry q : board.lfg())
            line(out, "Q", q.memberId(), q.kind(), q.nickname(), q.className(), q.level(), epoch(q.createdAt()), bit(q.afkSince() != null));
        return out.append(cardLines(me)).toString();
    }

    private String cardLines(long me) {
        StringBuilder out = new StringBuilder();
        for (Card c : findCards(me))
            line(out, "C", c.id(), c.kind(), c.partyId(), c.partyKind(), c.map(), c.spot(), c.nick(), c.className(), c.level());
        return out.toString();
    }

    private List<Card> findCards(long me) {
        return jdbc.query("""
            SELECT x.id, x.kind, p.id AS party_id, p.kind AS party_kind, p.map, p.spot, m.nickname, c.name AS class_name,
                   COALESCE((SELECT s.level FROM character_status s WHERE s.member_id=m.id ORDER BY s.updated_at DESC LIMIT 1), m.level, 1) AS level
            FROM party_pending x JOIN party p ON p.id=x.party_id JOIN member m ON m.id=x.initiator_id
                 LEFT JOIN character_class c ON c.id=m.class_id
            WHERE x.status='PENDING' AND ((x.kind='JOIN_REQUEST' AND p.leader_id=?)
                  OR (x.kind='INVITE' AND x.target_id=? AND NOT EXISTS(SELECT 1 FROM party_member pm WHERE pm.member_id=?)))
            ORDER BY x.created_at, x.id LIMIT 10
            """, (r, n) -> new Card(r.getLong("id"), "INVITE".equals(r.getString("kind")) ? "INVITE" : "REQUEST",
                r.getLong("party_id"), r.getString("party_kind"), r.getString("map"), r.getString("spot"),
                r.getString("nickname"), r.getString("class_name"), r.getInt("level")), me, me, me);
    }

    private static void line(StringBuilder out, Object... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) out.append('\t');
            out.append(fields[i] == null ? "" : clean(fields[i].toString()));
        }
        out.append('\n');
    }

    /** Sem TAB nem quebra de linha dentro de um campo. */
    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("[\\p{Cntrl}\\u2028\\u2029]+", " ").strip();
    }

    private static int bit(boolean value) { return value ? 1 : 0; }
    private static long epoch(Instant at) { return at == null ? 0 : at.getEpochSecond(); }
}
