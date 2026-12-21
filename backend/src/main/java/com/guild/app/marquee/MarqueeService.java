package com.guild.app.marquee;

import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.exception.AppException;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.shout.service.GameLanguage;
import com.guild.app.shout.service.ShoutService;
import com.guild.app.translate.service.ChatTranslator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Tarja (marquee) no jogo: um texto que passa da direita para a esquerda numa faixa colada no alto ou embaixo da tela
 * de todos os membros com a DLL. O Líder/Administrador liga, para, muda e remove pela DLL (Configurações > TARJA),
 * pelo nome do personagem, como o shout. Fica no banco (sobrevive a reiniciar o backend) e numa cópia em memória:
 * o shout, que toda DLL consulta a cada 5 s, leva a versão no cabeçalho {@link #VERSION_HEADER}, e a DLL só pede a
 * tarja quando a versão muda. "Parada" continua guardada (o Líder dá play de novo); "removida" apaga.
 * Membros com a tag "English Player" recebem o texto traduzido (PT -> EN) quando a tradução chega.
 */
@Service
@RequiredArgsConstructor
public class MarqueeService {
    public static final String VERSION_HEADER = "X-Cerberus-Marquee";
    public static final int MAX_LENGTH = 150;
    public static final int MIN_HEIGHT = 20, MAX_HEIGHT = 120;
    public static final int MIN_FONT = 10, MAX_FONT = 72;
    public static final int MIN_SPEED = 20, MAX_SPEED = 600;
    private static final Pattern HEX = Pattern.compile("[0-9A-Fa-f]{6}");

    private final JdbcTemplate jdbc;
    private final ShoutService shouts;
    private final AuditLogService audit;
    private final GameLanguage language;
    private final ChatTranslator translator;
    /** null = ainda não leu do banco; Optional.empty() = nenhuma tarja. */
    private final AtomicReference<Optional<Marquee>> current = new AtomicReference<>();
    private final ExecutorService translating = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "marquee-translate");
        t.setDaemon(true);
        return t;
    });
    Clock clock = Clock.systemUTC();

    public enum Position { TOP, BOTTOM }

    /** Cores em RRGGBB; backgroundAlpha em % (0 = sem fundo). */
    public record Marquee(long version, String text, String textEn, boolean playing, Position position, int height,
                          int fontSize, int speed, String background, int backgroundAlpha, String color, String author) {
        Marquee withEnglish(String english, long newVersion) {
            return new Marquee(newVersion, text, english, playing, position, height, fontSize, speed, background,
                backgroundAlpha, color, author);
        }

        /** Uma linha para a DLL (marquee_model.hpp), separada por TAB. */
        public String line(boolean english) {
            String shown = english && textEn != null ? textEn : text;
            return version + "\t" + (playing ? 1 : 0) + "\t" + position + "\t" + height + "\t" + fontSize + "\t" + speed
                + "\t" + background + "\t" + backgroundAlpha + "\t" + color + "\t" + (author == null ? "" : author)
                + "\t" + shown + "\n";
        }
    }

    public Optional<Marquee> current() {
        Optional<Marquee> cached = current.get();
        if (cached != null) return cached;
        List<Marquee> rows = jdbc.query("SELECT * FROM game_marquee WHERE id = 1", (rs, i) -> new Marquee(
            rs.getLong("version"), rs.getString("text"), rs.getString("text_en"), rs.getBoolean("playing"),
            Position.valueOf(rs.getString("position")), rs.getInt("height"), rs.getInt("font_size"), rs.getInt("speed"),
            rs.getString("background"), rs.getInt("background_alpha"), rs.getString("color"), rs.getString("updated_by")));
        Optional<Marquee> loaded = rows.stream().findFirst();
        current.compareAndSet(null, loaded);
        return current.get();
    }

    /** Testes: lê de novo do banco na próxima consulta. */
    void forget() {
        current.set(null);
    }

    /** Versão para o cabeçalho do shout; 0 = nenhuma tarja. */
    public long version() {
        return current().map(Marquee::version).orElse(0L);
    }

    /** Tarja para a DLL do personagem, no idioma dele; vazio sem tarja ou para quem não é membro aprovado. */
    public Optional<String> forGame(String character) {
        Optional<Marquee> marquee = current();
        if (marquee.isEmpty() || !shouts.isMember(character)) return Optional.empty();
        return Optional.of(marquee.get().line(language.isEnglish(character)));
    }

    /**
     * Grava a tarja mandada pela DLL do Líder/Administrador:
     * "tocando&lt;TAB&gt;TOP|BOTTOM&lt;TAB&gt;altura&lt;TAB&gt;fonte&lt;TAB&gt;velocidade&lt;TAB&gt;fundo&lt;TAB&gt;opacidade&lt;TAB&gt;cor&lt;TAB&gt;texto".
     */
    public synchronized Marquee save(String character, String body) {
        Member actor = actor(character);
        String[] f = body == null ? new String[0] : body.replace("\r", "").replace("\n", "").split("\t", 9);
        if (f.length != 9) throw invalid("Tarja inválida.");
        boolean playing = switch (f[0]) {
            case "1" -> true;
            case "0" -> false;
            default -> throw invalid("Tarja inválida.");
        };
        Position position;
        try { position = Position.valueOf(f[1]); } catch (IllegalArgumentException e) { throw invalid("Posição inválida."); }
        int height = number(f[2], MIN_HEIGHT, MAX_HEIGHT, "Altura inválida.");
        int font = number(f[3], MIN_FONT, MAX_FONT, "Tamanho da fonte inválido.");
        int speed = number(f[4], MIN_SPEED, MAX_SPEED, "Velocidade inválida.");
        String background = color(f[5]);
        int alpha = number(f[6], 0, 100, "Opacidade inválida.");
        String color = color(f[7]);
        String text = clean(f[8]);
        if (text.isEmpty()) throw invalid("Digite o texto da tarja.");
        if (text.length() > MAX_LENGTH) throw invalid("A tarja pode ter no máximo " + MAX_LENGTH + " caracteres.");

        Instant now = clock.instant();
        Optional<Marquee> previous = current();
        long version = Math.max(previous.map(m -> m.version() + 1).orElse(1L), now.toEpochMilli());
        // Texto igual: a tradução que já havia continua valendo.
        String english = previous.filter(m -> m.text().equals(text)).map(Marquee::textEn).orElse(null);
        Marquee next = new Marquee(version, text, english, playing, position, height, font, speed, background, alpha,
            color, actor.getNickname());
        jdbc.update("""
            INSERT INTO game_marquee (id, text, text_en, playing, position, height, font_size, speed, background,
                                      background_alpha, color, version, updated_by, updated_at)
            VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
            ON CONFLICT (id) DO UPDATE SET text = EXCLUDED.text, text_en = EXCLUDED.text_en, playing = EXCLUDED.playing,
                position = EXCLUDED.position, height = EXCLUDED.height, font_size = EXCLUDED.font_size,
                speed = EXCLUDED.speed, background = EXCLUDED.background, background_alpha = EXCLUDED.background_alpha,
                color = EXCLUDED.color, version = EXCLUDED.version, updated_by = EXCLUDED.updated_by,
                updated_at = EXCLUDED.updated_at
            """, text, english, playing, position.name(), height, font, speed, background, alpha, color, version,
            actor.getNickname());
        current.set(Optional.of(next));
        boolean changedText = previous.map(m -> !m.text().equals(text)).orElse(true);
        boolean changedState = previous.map(m -> m.playing() != playing).orElse(true);
        if (changedText || changedState) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("text", text);
            payload.put("playing", playing);
            payload.put("character", character.strip());
            audit.log(AuditLogType.MARQUEE_UPDATED, actor, null, payload);
        }
        if (english == null && language.anyEnglish()) translating.execute(() -> translate(next));
        return next;
    }

    /** Remove a tarja de todos; sem tarja não faz nada. */
    public synchronized void remove(String character) {
        Member actor = actor(character);
        Optional<Marquee> previous = current();
        if (previous.isEmpty()) return;
        jdbc.update("DELETE FROM game_marquee WHERE id = 1");
        current.set(Optional.empty());
        audit.log(AuditLogType.MARQUEE_REMOVED, actor, null,
            Map.of("text", previous.get().text(), "character", character.strip()));
    }

    /** PT -> EN para os "English Players"; sem tradução fica o próprio texto. */
    void translate(Marquee marquee) {
        String english = translator.translate(marquee.text(), "pt|en")
            .map(MarqueeService::clean).filter(t -> !t.isEmpty() && t.length() <= 400).orElse(marquee.text());
        synchronized (this) {
            Optional<Marquee> now = current.get();
            if (now == null || now.isEmpty() || now.get().version() != marquee.version()) return;
            // Versão nova: as DLLs dos "English Players" pedem de novo e recebem o texto traduzido.
            long version = Math.max(marquee.version() + 1, clock.instant().toEpochMilli());
            jdbc.update("UPDATE game_marquee SET text_en = ?, version = ? WHERE id = 1 AND version = ?",
                english, version, marquee.version());
            current.set(Optional.of(now.get().withEnglish(english, version)));
        }
    }

    private Member actor(String character) {
        return shouts.sender(character).orElseThrow(() ->
            new AppException("Só o Líder e os Administradores podem mexer na tarja.", HttpStatus.FORBIDDEN));
    }

    private static AppException invalid(String message) {
        return new AppException(message, HttpStatus.BAD_REQUEST);
    }

    private static int number(String text, int min, int max, String error) {
        try {
            int value = Integer.parseInt(text.strip());
            if (value < min || value > max) throw invalid(error);
            return value;
        } catch (NumberFormatException e) {
            throw invalid(error);
        }
    }

    private static String color(String text) {
        if (!HEX.matcher(text).matches()) throw invalid("Cor inválida.");
        return text.toUpperCase();
    }

    /** Uma linha só: a resposta da DLL é separada por TAB e quebra de linha. */
    static String clean(String text) {
        if (text == null) return "";
        return text.replaceAll("[\\p{Cntrl}\\u2028\\u2029]+", " ").replaceAll(" {2,}", " ").trim();
    }
}
