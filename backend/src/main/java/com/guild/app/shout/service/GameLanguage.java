package com.guild.app.shout.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Idioma da DLL por personagem: "en" para membros com a tag "English Player", "pt" para os outros. Toda DLL
 * pergunta pelo shout a cada 5 s, então a lista fica em memória (relida a cada {@link #REFRESH} ou na hora
 * em que a tag muda) e a consulta não toca no banco.
 */
@Component
public class GameLanguage {
    public static final String HEADER = "X-Cerberus-Lang";
    static final Duration REFRESH = Duration.ofMinutes(1);

    private final JdbcTemplate jdbc;
    Clock clock = Clock.systemUTC();
    private volatile Set<String> english;
    private volatile Instant loadedAt = Instant.EPOCH;

    public GameLanguage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isEnglish(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return false;
        return english().contains(character.strip().toLowerCase(Locale.ROOT));
    }

    /** Há alguém com a tag (senão nem vale traduzir os shouts). */
    public boolean anyEnglish() {
        return !english().isEmpty();
    }

    /** Valor do cabeçalho {@link #HEADER} para a DLL. */
    public String code(String character) {
        return isEnglish(character) ? "en" : "pt";
    }

    /** Textos do site que a DLL mostra como vieram (erros, mensagens do leilão, chat de grupo): ver {@link GameText}. */
    private static final GameText ENGLISH = GameText.load();

    /** O texto no idioma do personagem; sem tradução conhecida vai como está. */
    public String text(String character, String portuguese) {
        if (portuguese == null || !isEnglish(character)) return portuguese;
        return ENGLISH.translate(portuguese);
    }

    /** A tag mudou: relê na próxima consulta. */
    public void forget() {
        english = null;
    }

    private Set<String> english() {
        Set<String> set = english;
        Instant now = clock.instant();
        if (set == null || !now.isBefore(loadedAt.plus(REFRESH))) {
            Set<String> loaded = new HashSet<>();
            jdbc.query("SELECT nickname FROM member WHERE english_player AND status <> 'EXCLUIDO'",
                r -> { loaded.add(r.getString(1).strip().toLowerCase(Locale.ROOT)); });
            english = set = Set.copyOf(loaded);
            loadedAt = now;
        }
        return set;
    }
}
