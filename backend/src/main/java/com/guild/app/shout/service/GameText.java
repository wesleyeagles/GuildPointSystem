package com.guild.app.shout.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dicionário PT→EN dos textos que o site manda para a DLL (erros, mensagens do leilão, avisos do chat de grupo),
 * lido de {@code i18n/game-en.txt}: uma linha "português &gt;&gt; inglês". {0}, {1}… são valores que mudam (nick,
 * pontos); um valor que também está no dicionário vai traduzido ("1 hora" → "1 hour"). Funciona como o
 * dicionário do site (frontend/src/Shared/i18n): o que não está aqui vai como está, em português.
 */
public final class GameText {
    static final String RESOURCE = "/i18n/game-en.txt";

    private record Template(Pattern regex, String output, int literalLength) {}

    private final Map<String, String> exact = new HashMap<>();
    private final List<Template> templates = new ArrayList<>();

    private GameText() {}

    public static GameText load() {
        try (InputStream in = GameText.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Falta " + RESOURCE);
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static GameText parse(List<String> lines) {
        GameText text = new GameText();
        int number = 0;
        for (String line : lines) {
            number++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split(" >> ", -1);
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank())
                throw new IllegalStateException(RESOURCE + ":" + number + ": esperado \"português >> inglês\"");
            text.add(normalize(parts[0]), parts[1].strip());
        }
        // Mais específico primeiro: "Lance recusado: o lance mínimo é {0}…" ganha de "{0} deu um lance de {1} pts".
        text.templates.sort(Comparator.comparingInt(Template::literalLength).reversed());
        return text;
    }

    private void add(String source, String output) {
        if (!source.matches(".*\\{\\d+}.*")) {
            exact.put(source, output);
            return;
        }
        StringBuilder regex = new StringBuilder("^");
        int literal = 0;
        Matcher m = Pattern.compile("\\{(\\d+)}").matcher(source);
        int last = 0;
        while (m.find()) {
            String piece = source.substring(last, m.start());
            literal += piece.length();
            regex.append(Pattern.quote(piece)).append("(?<p").append(m.group(1)).append(">.*?)");
            last = m.end();
        }
        String tail = source.substring(last);
        literal += tail.length();
        regex.append(Pattern.quote(tail)).append('$');
        templates.add(new Template(Pattern.compile(regex.toString(), Pattern.DOTALL), output, literal));
    }

    /** O texto em inglês, ou o próprio texto se não houver tradução. */
    public String translate(String portuguese) {
        if (portuguese == null || portuguese.isBlank()) return portuguese;
        String core = normalize(portuguese);
        String found = exact.get(core);
        if (found != null) return found;
        for (Template t : templates) {
            Matcher m = t.regex().matcher(core);
            if (!m.matches()) continue;
            Matcher slot = Pattern.compile("\\{(\\d+)}").matcher(t.output());
            StringBuilder out = new StringBuilder();
            while (slot.find()) {
                String value;
                try {
                    value = m.group("p" + slot.group(1));
                } catch (IllegalArgumentException e) {
                    value = "";
                }
                if (value == null) value = "";
                // O valor também pode ser texto conhecido ("5 minutos" em "{0} adicionou {1} ao leilão.").
                slot.appendReplacement(out, Matcher.quoteReplacement(value.isBlank() || value.equals(core) ? value : translate(value)));
            }
            slot.appendTail(out);
            return out.toString();
        }
        return portuguese;
    }

    /** Quantas entradas (testes). */
    int size() {
        return exact.size() + templates.size();
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }
}
