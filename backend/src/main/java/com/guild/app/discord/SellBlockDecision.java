package com.guild.app.discord;

import com.guild.app.member.entity.Member;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Decide o que fazer com as linhas lidas de uma print: quais contas do site bloquear e até quando.
 * O membro sai do nick na print, não de quem mandou: qualquer um pode mandar a print de qualquer membro
 * (o bloqueio só restringe a venda e nunca é encurtado).
 */
final class SellBlockDecision {

    record Target(Member member, LocalDate until, String character) {}

    record Result(List<Target> targets, List<String> problems) {}

    private static final DateTimeFormatter BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private SellBlockDecision() {}

    /**
     * @param byCharacter contas do site que usam o personagem (ver {@link #normalize} para o que conta como igual)
     */
    static Result decide(List<SellBlockScreenshotReader.Row> rows, Collection<String> allowedGuilds,
                         LocalDate today, Function<String, List<Member>> byCharacter) {
        List<Target> targets = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (var row : rows) {
            String character = row.character() == null ? "" : row.character().trim();
            if (character.isEmpty()) continue;
            String date = row.lockedUntil() == null ? "" : row.lockedUntil().trim();
            if (date.isEmpty()) {
                problems.add(character + ": a print não mostra bloqueio de venda.");
                continue;
            }
            LocalDate until;
            try {
                until = LocalDate.parse(date);
            } catch (DateTimeParseException e) {
                problems.add(character + ": não entendi a data do bloqueio (" + date + ").");
                continue;
            }
            if (until.isBefore(today)) {
                problems.add(character + ": o bloqueio venceu em " + until.format(BR) + ".");
                continue;
            }
            String guild = row.guild() == null ? "" : row.guild().trim();
            if (allowedGuilds.stream().noneMatch(g -> sameGuild(g, guild))) {
                problems.add(character + ": a guild na print é " + (guild.isEmpty() ? "nenhuma" : guild)
                        + ", não a nossa.");
                continue;
            }
            List<Member> accounts = byCharacter.apply(character).stream()
                    .filter(m -> m.getDeletedAt() == null).toList();
            if (accounts.isEmpty()) {
                problems.add(character + ": nenhum membro do site com esse nick.");
                continue;
            }
            for (Member account : accounts) targets.add(new Target(account, until, character));
        }
        return new Result(targets, problems);
    }

    /**
     * A leitura às vezes erra uma letra no nome da guild ("BlackListT" no lugar de "BlackLisT"): aceita até uma
     * letra trocada, sobrando ou faltando, só em nomes com 6 letras ou mais. O membro já é conferido pelo nick.
     */
    static boolean sameGuild(String expected, String read) {
        String a = normalize(expected), b = normalize(read);
        if (a.equals(b)) return true;
        return a.length() >= 6 && distance(a, b) <= 1;
    }

    /** Distância de edição (Levenshtein). */
    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    /** Sem caixa e sem espaços; I/l e 0/O se confundem na leitura e nos nomes do jogo. */
    static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replace(" ", "").replace('i', 'l').replace('0', 'o');
    }
}
