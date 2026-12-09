package com.guild.app.guildchat.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Fila em memória do /guild unificado: o que um membro escreveu no /guild da guild dele, para os membros das outras
 * guilds da lista. Só guarda o último minuto: quem entra depois não recebe histórico, como no chat do jogo.
 * Os textos são os bytes do chat do jogo como Latin-1 (a DLL repassa os bytes sem converter), o site só repassa.
 */
public class GuildChatRelay {
    public static final Duration KEEP = Duration.ofSeconds(60);
    /** Quem ficou mais tempo sem perguntar não recebe o atrasado (ex.: voltou da tela de loading). */
    public static final Duration DELIVER = Duration.ofSeconds(30);
    public static final int MAX_KEPT = 500;

    public record Message(long id, String guild, String speaker, String text, Instant at) {}

    /** cursor = id para o próximo "after"; messages = o que chegou das outras guilds depois de "after". */
    public record Batch(long cursor, List<Message> messages) {}

    private final Clock clock;
    private final Deque<Message> kept = new ArrayDeque<>();
    private long lastId;

    /** Ids começam na hora em ms: nunca 0 (0 = DLL acabou de ligar) e, depois de reiniciar o site, maiores que antes. */
    public GuildChatRelay(Clock clock) {
        this.clock = clock;
        lastId = clock.millis();
    }

    public synchronized void add(String guild, String speaker, String text) {
        Instant now = clock.instant();
        kept.addLast(new Message(++lastId, guild, speaker, text, now));
        trim(now);
    }

    /**
     * Mensagens de outras guilds com id &gt; after. after 0 (DLL acabou de ligar) ou maior que o último id (site
     * reiniciou) só devolve o cursor: nada do que foi dito antes aparece.
     */
    public synchronized Batch since(String guild, long after) {
        Instant now = clock.instant();
        trim(now);
        if (after <= 0 || after > lastId) return new Batch(lastId, List.of());
        List<Message> out = new ArrayList<>();
        Instant oldest = now.minus(DELIVER);
        for (Message m : kept)
            if (m.id() > after && !m.guild().equals(guild) && !m.at().isBefore(oldest)) out.add(m);
        return new Batch(lastId, out);
    }

    private void trim(Instant now) {
        Instant oldest = now.minus(KEEP);
        while (!kept.isEmpty() && (kept.size() > MAX_KEPT || kept.peekFirst().at().isBefore(oldest))) kept.removeFirst();
    }
}
