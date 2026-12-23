package com.guild.app.gamead;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.shout.service.GameLanguage;
import com.guild.app.shout.service.ShoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AD no jogo: o Administrador/Líder sobe um MP4 (Admin -> DLL) e aperta "Tocar agora". O shout, que toda DLL
 * consulta a cada 5 s, leva a versão no cabeçalho {@link #VERSION_HEADER} (0 = nada tocando); quando muda, a DLL
 * 1.94.0+ pede {@code GET /api/ads/game}, baixa o arquivo (só uma vez, confere o sha256) e toca pequeno no canto
 * esquerdo da tela, com som e sem botão de fechar. Quem tem a tag "English Player" não recebe. O "tocar" vale por
 * {@link #PLAY_WINDOW}: quem entra no jogo depois disso não vê mais.
 * O arquivo que está tocando fica numa cópia em memória: os membros baixam ao mesmo tempo e todos usam o mesmo array.
 */
@Service
@RequiredArgsConstructor
public class GameAdService {
    public static final String VERSION_HEADER = "X-Cerberus-Ad";
    public static final Duration PLAY_WINDOW = Duration.ofMinutes(2);
    public static final int MAX_BYTES = 20 * 1024 * 1024;
    public static final int MAX_NAME = 120;
    public static final int MAX_AUDIENCE = 200;

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final ShoutService shouts;
    private final GameLanguage language;
    private final AuditLogService audit;
    /** null = ainda não leu do banco; Optional.empty() = nada tocando. */
    private final AtomicReference<Optional<Play>> current = new AtomicReference<>();
    private final AtomicReference<CachedFile> cached = new AtomicReference<>();
    private Clock clock = Clock.systemUTC();

    /** Testes: relógio fixo (pelo método: o campo do proxy do Spring não é o do serviço). */
    public void useClock(Clock value) { clock = value; }

    /**
     * audience: ids dos membros escolhidos; null = todos os membros. characters: nicks de fora da guild (aliados com a
     * allyinfo 1.5.0+), em minúsculas, que recebem além dos membros.
     */
    public record Play(long version, long adId, int size, String sha256, Instant startedAt, Set<Long> audience,
                       Set<String> characters) {}
    public record Ad(long id, String name, int size, String sha256, String uploadedBy, Instant createdAt) {}
    /** audience: nicks da lista (vazia quando allMembers); characters: personagens aliados. */
    public record Playing(long adId, String name, String startedBy, Instant startedAt, boolean live, boolean allMembers,
                          List<String> audience, List<String> characters) {}
    /** characters: nicks de personagens aliados (DLL allyinfo), opcionais. */
    public record PlayRequest(Boolean allMembers, List<Long> memberIds, List<String> characters) {
        public PlayRequest(Boolean allMembers, List<Long> memberIds) { this(allMembers, memberIds, null); }
    }
    public static final int MAX_CHARACTER = 40;
    /** Vazio para quem não é Admin/Líder. */
    public record View(boolean canManage, List<Ad> ads, Playing playing, int maxBytes) {}
    public record CachedFile(long id, byte[] data) {}

    // ---------------------------------------------------------------- site

    private static boolean manager(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null && m.getSuspendedAt() == null
            && m.getRole().isAtLeast(Role.ADMINISTRADOR);
    }

    private Member admin(MemberPrincipal actor) {
        Member m = members.findById(actor.getId())
            .orElseThrow(() -> new AppException("Membro não encontrado", HttpStatus.NOT_FOUND));
        if (!manager(m)) throw new AppException("Só Admin ou Líder mexe nos ADs do jogo.", HttpStatus.FORBIDDEN);
        return m;
    }

    @Transactional(readOnly = true)
    public View view(MemberPrincipal actor) {
        Optional<Member> m = members.findById(actor.getId());
        if (m.isEmpty() || !manager(m.get())) return new View(false, List.of(), null, MAX_BYTES);
        return new View(true, ads(), playing(), MAX_BYTES);
    }

    private List<Ad> ads() {
        return jdbc.query("""
            SELECT a.id, a.name, a.file_size, a.sha256, a.created_at, m.nickname FROM game_ad a
            LEFT JOIN member m ON m.id = a.uploaded_by ORDER BY a.created_at DESC, a.id DESC""",
            (r, n) -> new Ad(r.getLong("id"), r.getString("name"), r.getInt("file_size"), r.getString("sha256"),
                r.getString("nickname"), r.getTimestamp("created_at").toInstant()));
    }

    private Playing playing() {
        return jdbc.query("""
            SELECT p.ad_id, a.name, m.nickname, p.started_at, p.all_members FROM game_ad_play p
            JOIN game_ad a ON a.id = p.ad_id LEFT JOIN member m ON m.id = p.started_by WHERE p.id = 1""",
            (r, n) -> {
                Instant started = r.getTimestamp("started_at").toInstant();
                boolean all = r.getBoolean("all_members");
                List<String> audience = all ? List.of() : jdbc.queryForList("""
                    SELECT m.nickname FROM game_ad_play_member g JOIN member m ON m.id = g.member_id
                    ORDER BY lower(m.nickname)""", String.class);
                List<String> characters = jdbc.queryForList(
                    "SELECT character_name FROM game_ad_play_character ORDER BY character_name", String.class);
                return new Playing(r.getLong("ad_id"), r.getString("name"), r.getString("nickname"), started,
                    live(started), all, audience, characters);
            }).stream().findFirst().orElse(null);
    }

    private boolean live(Instant startedAt) {
        return clock.instant().isBefore(startedAt.plus(PLAY_WINDOW));
    }

    /** MP4 (caixa "ftyp" no começo), até {@link #MAX_BYTES}. */
    @Transactional
    public View upload(MemberPrincipal actor, String name, byte[] data) {
        Member admin = admin(actor);
        if (data == null || data.length == 0) throw invalid("Escolha o arquivo MP4.");
        if (data.length > MAX_BYTES) throw invalid("O vídeo pode ter no máximo " + MAX_BYTES / (1024 * 1024) + " MB.");
        if (!isMp4(data)) throw invalid("O arquivo precisa ser um vídeo MP4.");
        String clean = name == null ? "" : name.strip().replaceAll("\\.[Mm][Pp]4$", "").replaceAll("[\\t\\r\\n]", " ");
        if (clean.isEmpty()) clean = "AD";
        if (clean.length() > MAX_NAME) clean = clean.substring(0, MAX_NAME);
        String sha = sha256(data);
        jdbc.update("INSERT INTO game_ad(name, file_data, file_size, sha256, uploaded_by, created_at) VALUES (?,?,?,?,?,?)",
            clean, data, data.length, sha, admin.getId(), Timestamp.from(clock.instant()));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", clean);
        payload.put("size", data.length);
        audit.log(AuditLogType.GAME_AD_UPLOADED, admin, null, payload);
        return new View(true, ads(), playing(), MAX_BYTES);
    }

    static boolean isMp4(byte[] data) {
        return data.length >= 12 && data[4] == 'f' && data[5] == 't' && data[6] == 'y' && data[7] == 'p';
    }

    /**
     * Toca agora para todos os membros online ou só para a lista escolhida. "English Player" nunca recebe, nem estando
     * na lista.
     */
    @Transactional
    public synchronized View play(MemberPrincipal actor, long adId, PlayRequest request) {
        Member admin = admin(actor);
        boolean all = request == null || request.allMembers() == null || request.allMembers();
        Set<String> characters = new LinkedHashSet<>();
        for (String name : request == null || request.characters() == null ? List.<String>of() : request.characters()) {
            String clean = name == null ? "" : name.strip().toLowerCase(java.util.Locale.ROOT);
            if (clean.isEmpty()) continue;
            if (clean.length() > MAX_CHARACTER || clean.chars().anyMatch(c -> c < ' ' || c == '\t'))
                throw invalid("Nick de aliado inválido: " + name.strip());
            characters.add(clean);
        }
        if (characters.size() > MAX_AUDIENCE) throw invalid("No máximo " + MAX_AUDIENCE + " aliados na lista.");
        Set<Long> audience = null;
        if (!all) {
            audience = new LinkedHashSet<>();
            for (Long id : request.memberIds() == null ? List.<Long>of() : request.memberIds())
                if (id != null) audience.add(id);
            if (audience.isEmpty() && characters.isEmpty()) throw invalid("Escolha os membros que vão ver o AD.");
            if (audience.size() > MAX_AUDIENCE) throw invalid("No máximo " + MAX_AUDIENCE + " membros na lista.");
            for (Long id : audience)
                if (members.findById(id).filter(m -> m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null).isEmpty())
                    throw new AppException("Membro não encontrado", HttpStatus.NOT_FOUND);
        }
        List<Object[]> rows = jdbc.query("SELECT name, file_size, sha256 FROM game_ad WHERE id = ?",
            (r, n) -> new Object[] {r.getString(1), r.getInt(2), r.getString(3)}, adId);
        if (rows.isEmpty()) throw new AppException("AD não encontrado.", HttpStatus.NOT_FOUND);
        Instant now = clock.instant();
        long version = Math.max(current().map(p -> p.version() + 1).orElse(1L), now.toEpochMilli());
        jdbc.update("""
            INSERT INTO game_ad_play(id, ad_id, version, started_by, started_at, all_members) VALUES (1, ?, ?, ?, ?, ?)
            ON CONFLICT (id) DO UPDATE SET ad_id = EXCLUDED.ad_id, version = EXCLUDED.version,
                started_by = EXCLUDED.started_by, started_at = EXCLUDED.started_at, all_members = EXCLUDED.all_members""",
            adId, version, admin.getId(), Timestamp.from(now), all);
        jdbc.update("DELETE FROM game_ad_play_member");
        if (audience != null) for (Long id : audience) jdbc.update("INSERT INTO game_ad_play_member(member_id) VALUES (?)", id);
        jdbc.update("DELETE FROM game_ad_play_character");
        for (String c : characters) jdbc.update("INSERT INTO game_ad_play_character(character_name) VALUES (?)", c);
        current.set(Optional.of(new Play(version, adId, (Integer) rows.get(0)[1], (String) rows.get(0)[2], now,
            audience == null ? null : Set.copyOf(audience), Set.copyOf(characters))));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", rows.get(0)[0]);
        payload.put("allMembers", all);
        if (audience != null) payload.put("members", audience.size());
        if (!characters.isEmpty()) payload.put("allies", List.copyOf(characters));
        audit.log(AuditLogType.GAME_AD_PLAYED, admin, null, payload);
        return new View(true, ads(), playing(), MAX_BYTES);
    }

    @Transactional
    public synchronized View delete(MemberPrincipal actor, long adId) {
        Member admin = admin(actor);
        List<String> names = jdbc.queryForList("SELECT name FROM game_ad WHERE id = ?", String.class, adId);
        if (names.isEmpty()) throw new AppException("AD não encontrado.", HttpStatus.NOT_FOUND);
        jdbc.update("DELETE FROM game_ad WHERE id = ?", adId);  // o "tocando" dele sai junto (ON DELETE CASCADE)
        current.set(null);
        CachedFile file = cached.get();
        if (file != null && file.id() == adId) cached.set(null);
        audit.log(AuditLogType.GAME_AD_DELETED, admin, null, Map.of("name", names.get(0)));
        return new View(true, ads(), playing(), MAX_BYTES);
    }

    // ---------------------------------------------------------------- jogo

    private Optional<Play> current() {
        Optional<Play> known = current.get();
        if (known != null) return known;
        Optional<Play> loaded = jdbc.query("""
            SELECT p.version, p.ad_id, a.file_size, a.sha256, p.started_at, p.all_members FROM game_ad_play p
            JOIN game_ad a ON a.id = p.ad_id WHERE p.id = 1""",
            (r, n) -> new Play(r.getLong(1), r.getLong(2), r.getInt(3), r.getString(4), r.getTimestamp(5).toInstant(),
                r.getBoolean(6) ? null : Set.copyOf(jdbc.queryForList("SELECT member_id FROM game_ad_play_member", Long.class)),
                Set.copyOf(jdbc.queryForList("SELECT character_name FROM game_ad_play_character", String.class))))
            .stream().findFirst();
        current.compareAndSet(null, loaded);
        return current.get();
    }

    /** Testes: lê de novo do banco. */
    public void forget() {
        current.set(null);
        cached.set(null);
    }

    /** Versão para o cabeçalho do shout; 0 = nada tocando (ou o "tocar" já passou de {@link #PLAY_WINDOW}). */
    public long version() {
        return current().filter(p -> live(p.startedAt())).map(Play::version).orElse(0L);
    }

    /**
     * "versão TAB id TAB bytes TAB sha256" para a DLL; vazio sem AD tocando, para "English Player", para não membros e
     * para quem não está na lista (quando não é para todos).
     */
    public Optional<String> forGame(String character) {
        Optional<Play> play = current().filter(p -> live(p.startedAt()));
        if (play.isEmpty() || character == null || character.isBlank() || language.isEnglish(character)) return Optional.empty();
        Play p = play.get();
        // Aliado da lista (allyinfo 1.5.0+): recebe sem ser membro.
        boolean ally = p.characters().contains(character.strip().toLowerCase(java.util.Locale.ROOT));
        if (!ally) {
            if (!shouts.isMember(character)) return Optional.empty();
            if (p.audience() != null && members.findByGameCharacter(character.strip()).stream()
                    .noneMatch(m -> p.audience().contains(m.getId())))
                return Optional.empty();
        }
        return Optional.of(p.version() + "\t" + p.adId() + "\t" + p.size() + "\t" + p.sha256() + "\n");
    }

    /** O MP4 para a DLL baixar; o que está tocando fica em memória. */
    public Optional<byte[]> file(long adId) {
        CachedFile file = cached.get();
        if (file != null && file.id() == adId) return Optional.of(file.data());
        List<byte[]> rows = jdbc.query("SELECT file_data FROM game_ad WHERE id = ?", (r, n) -> r.getBytes(1), adId);
        if (rows.isEmpty()) return Optional.empty();
        if (current().map(p -> p.adId() == adId).orElse(false)) cached.set(new CachedFile(adId, rows.get(0)));
        return Optional.of(rows.get(0));
    }

    // ---------------------------------------------------------------- util

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static AppException invalid(String message) {
        return new AppException(message, HttpStatus.BAD_REQUEST);
    }
}
