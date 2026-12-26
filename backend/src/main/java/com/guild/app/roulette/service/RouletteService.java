package com.guild.app.roulette.service;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.shout.service.ShoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.IntUnaryOperator;

/**
 * Roleta no jogo: Admin/Líder escolhe os membros e escreve o prêmio (ou o motivo) nas Configurações da DLL (aba ROLETA, 2.4.0+). O vencedor é sorteado aqui, na
 * hora de criar; a DLL (1.47.0+) busca em GET /api/roulettes/game e mostra a roleta no meio da tela de quem pode ver.
 * Quem vê é escolhido na criação: uma lista de membros (ex.: só os participantes) ou todos os membros.
 * Todo mundo vê a mesma coisa porque a resposta traz quanto tempo passou desde a criação:
 * {@link #LEAD} de contagem, {@link #SPIN} girando e {@link #HOLD} mostrando o vencedor. Uma roleta por vez.
 */
@Service
@RequiredArgsConstructor
public class RouletteService {
    public static final Duration LEAD = Duration.ofSeconds(7);
    public static final Duration SPIN = Duration.ofSeconds(10);
    public static final Duration HOLD = Duration.ofSeconds(12);
    public static final Duration SHOWN = LEAD.plus(SPIN).plus(HOLD);
    public static final int MIN_ENTRIES = 2, MAX_ENTRIES = 40, MAX_PRIZE = 60;

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final AuditLogService audit;
    private final ShoutService shouts;
    private Clock clock = Clock.systemUTC();
    private IntUnaryOperator draw = new SecureRandom()::nextInt;

    /** Testes: relógio fixo. */
    public void useClock(Clock value) { clock = value; }

    /** Testes: sorteio previsível (recebe o número de participantes, devolve a posição). */
    public void useDraw(Random random) { draw = random::nextInt; }

    /** viewerIds: quem vê no jogo; ignorado com allMembers. */
    public record NewRoulette(String prize, List<Long> memberIds, List<Long> viewerIds, Boolean allMembers) {}
    public record GameRoulette(long id, long elapsedMs, int winner, String prize, List<String> entries) {}

    // ---------------------------------------------------------------- criação

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }

    /** Líder/Administrador dono do personagem (mesma regra do shout e da tarja). */
    private Member creator(String character) {
        return shouts.sender(character)
            .orElseThrow(() -> new AppException("Só Admin ou Líder cria roleta.", HttpStatus.FORBIDDEN));
    }

    /** Quem pode entrar na roleta, para a aba ROLETA da DLL: "id TAB 1 se é quem pergunta, senão 0 TAB nick" por linha. */
    @Transactional(readOnly = true)
    public String memberLines(String character) {
        Member me = creator(character);
        StringBuilder out = new StringBuilder();
        members.findByStatusOrderByPointsDesc(MemberStatus.APROVADO).stream().filter(RouletteService::eligible)
            .sorted(Comparator.comparing(Member::getNickname, String.CASE_INSENSITIVE_ORDER))
            .forEach(m -> out.append(m.getId()).append('\t').append(m.getId().equals(me.getId()) ? 1 : 0).append('\t')
                .append(m.getNickname().replaceAll("[\\p{Cntrl}]", " ")).append('\n'));
        return out.toString();
    }

    /**
     * Pedido da DLL, três linhas: prêmio; ids dos participantes separados por vírgula; ids de quem vê, ou "ALL".
     */
    public static NewRoulette parse(String body) {
        String[] lines = body == null ? new String[0] : body.replace("\r", "").split("\n", -1);
        if (lines.length < 3) throw new AppException("Roleta inválida.", HttpStatus.BAD_REQUEST);
        boolean all = lines[2].strip().equals("ALL");
        return new NewRoulette(lines[0], ids(lines[1]), all ? List.of() : ids(lines[2]), all);
    }

    private static List<Long> ids(String line) {
        List<Long> out = new ArrayList<>();
        try {
            for (String part : line.split(",")) if (!part.isBlank()) out.add(Long.parseLong(part.strip()));
        } catch (NumberFormatException e) {
            throw new AppException("Roleta inválida.", HttpStatus.BAD_REQUEST);
        }
        return out;
    }

    /** Uma linha só, sem TAB nem quebra (a DLL lê o prêmio como o último campo da linha). */
    static String cleanPrize(String prize) {
        if (prize == null) return "";
        return prize.replaceAll("[\\p{Cntrl}\\u2028\\u2029]", " ").replaceAll("\\s+", " ").strip();
    }

    private List<String> entries(long rouletteId) {
        return jdbc.queryForList("SELECT nickname FROM roulette_entry WHERE roulette_id=? ORDER BY position", String.class, rouletteId);
    }

    @Transactional
    public long create(NewRoulette body, String character) {
        Member admin = creator(character);
        if (body == null) throw new AppException("Escolha os membros.", HttpStatus.BAD_REQUEST);
        String prize = cleanPrize(body.prize());
        if (prize.isEmpty()) throw new AppException("Escreva o prêmio ou o motivo da roleta.", HttpStatus.BAD_REQUEST);
        if (prize.length() > MAX_PRIZE) throw new AppException("Prêmio com no máximo " + MAX_PRIZE + " letras.", HttpStatus.BAD_REQUEST);
        LinkedHashSet<Long> ids = new LinkedHashSet<>(body.memberIds() == null ? List.of() : body.memberIds());
        ids.remove(null);
        if (ids.size() < MIN_ENTRIES) throw new AppException("Escolha pelo menos " + MIN_ENTRIES + " membros.", HttpStatus.BAD_REQUEST);
        if (ids.size() > MAX_ENTRIES) throw new AppException("No máximo " + MAX_ENTRIES + " membros na roleta.", HttpStatus.BAD_REQUEST);
        List<Member> entrants = new ArrayList<>();
        for (Long id : ids) entrants.add(eligibleMember(id));
        boolean allMembers = Boolean.TRUE.equals(body.allMembers());
        LinkedHashSet<Long> viewerIds = new LinkedHashSet<>();
        if (!allMembers) {
            if (body.viewerIds() != null) viewerIds.addAll(body.viewerIds());
            viewerIds.remove(null);
            if (viewerIds.isEmpty()) throw new AppException("Escolha quem vê a roleta no jogo.", HttpStatus.BAD_REQUEST);
            for (Long id : viewerIds) eligibleMember(id);
        }
        Instant now = clock.instant();
        // Uma por vez: a de agora ainda está na tela de alguém.
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM roulette WHERE created_at>?)",
                Boolean.class, Timestamp.from(now.minus(SHOWN)))))
            throw new AppException("Já tem uma roleta girando. Espere ela terminar.", HttpStatus.CONFLICT);
        int winner = draw.applyAsInt(entrants.size());
        if (winner < 0 || winner >= entrants.size()) winner = 0;
        Long id = jdbc.queryForObject("""
            INSERT INTO roulette(created_by,prize,all_viewers,winner_index,created_at) VALUES(?,?,?,?,?) RETURNING id""",
            Long.class, admin.getId(), prize, allMembers, winner, Timestamp.from(now));
        for (int i = 0; i < entrants.size(); i++)
            jdbc.update("INSERT INTO roulette_entry(roulette_id,position,member_id,nickname) VALUES(?,?,?,?)",
                id, i, entrants.get(i).getId(), entrants.get(i).getNickname());
        for (Long viewer : viewerIds) jdbc.update("INSERT INTO roulette_viewer(roulette_id,member_id) VALUES(?,?)", id, viewer);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("prize", prize);
        payload.put("winner", entrants.get(winner).getNickname());
        payload.put("entries", entrants.stream().map(Member::getNickname).toList());
        if (allMembers) payload.put("allMembers", true);
        else payload.put("viewers", viewerIds.size());
        audit.log(AuditLogType.ROULETTE_SPUN, admin, entrants.get(winner), payload);
        return id;
    }

    private Member eligibleMember(Long id) {
        return members.findById(id).filter(RouletteService::eligible)
            .orElseThrow(() -> new AppException("Membro não encontrado", HttpStatus.NOT_FOUND));
    }

    // ---------------------------------------------------------------- jogo

    /** A roleta na tela agora, se este personagem pode ver. */
    @Transactional(readOnly = true)
    public Optional<GameRoulette> current(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        Instant now = clock.instant();
        // A DLL de todo mundo consulta a cada 5 s: sem roleta na tela, nem procura o membro.
        record Row(long id, boolean allMembers, int winner, String prize, Instant createdAt) {}
        Optional<Row> row = jdbc.query("""
            SELECT id,all_viewers,winner_index,prize,created_at FROM roulette WHERE created_at>? AND created_at<=?
            ORDER BY created_at DESC, id DESC LIMIT 1""",
            (r, n) -> new Row(r.getLong(1), r.getBoolean(2), r.getInt(3), r.getString(4), r.getTimestamp(5).toInstant()),
            Timestamp.from(now.minus(SHOWN)), Timestamp.from(now)).stream().findFirst();
        if (row.isEmpty()) return Optional.empty();
        Optional<Member> member = members.findByGameCharacter(character.strip()).stream().filter(RouletteService::eligible).findFirst();
        if (member.isEmpty()) return Optional.empty();
        if (!row.get().allMembers() && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM roulette_viewer WHERE roulette_id=? AND member_id=?)",
                Boolean.class, row.get().id(), member.get().getId())))
            return Optional.empty();
        List<String> entries = entries(row.get().id());
        if (row.get().winner() >= entries.size()) return Optional.empty();
        long elapsed = Duration.between(row.get().createdAt(), now).toMillis();
        return Optional.of(new GameRoulette(row.get().id(), Math.max(0, elapsed), row.get().winner(), row.get().prize(), entries));
    }

    /**
     * "id TAB decorrido TAB contagem TAB giro TAB vencedor na tela TAB vencedor TAB prêmio" (tempos em ms; vencedor
     * = posição, a partir de 0) e um nick por linha, na ordem da roleta.
     */
    public static String format(GameRoulette r) {
        StringBuilder out = new StringBuilder();
        out.append(r.id()).append('\t').append(r.elapsedMs()).append('\t').append(LEAD.toMillis()).append('\t')
            .append(SPIN.toMillis()).append('\t').append(HOLD.toMillis()).append('\t').append(r.winner()).append('\t')
            .append(cleanPrize(r.prize())).append('\n');
        for (String nick : r.entries()) out.append(nick.replaceAll("[\\t\\r\\n]", " ")).append('\n');
        return out.toString();
    }
}
