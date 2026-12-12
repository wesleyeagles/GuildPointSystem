package com.guild.app.chatgroup.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Fila em memória dos grupos do Chat+: mensagens e avisos (speaker vazio) dos últimos 2 minutos. Quem manda também
 * recebe a própria mensagem (a DLL mostra o que veio do site, assim a ordem é igual para todos). Histórico fica na DLL.
 */
public class ChatGroupRelay {
    public static final Duration KEEP = Duration.ofSeconds(120);
    public static final int MAX_KEPT = 2000;

    public record Message(long id, long group, String speaker, String text, Instant at) {}

    public record Batch(long cursor, List<Message> messages) {}

    private final Clock clock;
    private final Deque<Message> kept = new ArrayDeque<>();
    private long lastId;

    /** Ids começam na hora em ms: nunca 0 e, depois de reiniciar o site, maiores que antes. */
    public ChatGroupRelay(Clock clock) {
        this.clock = clock;
        lastId = clock.millis();
    }

    public synchronized void add(long group, String speaker, String text) {
        Instant now = clock.instant();
        kept.addLast(new Message(++lastId, group, speaker, text, now));
        trim(now);
    }

    /** Mensagens dos grupos com id &gt; after. after 0 (DLL acabou de ligar) ou do futuro só devolve o cursor. */
    public synchronized Batch since(Set<Long> groups, long after) {
        trim(clock.instant());
        if (after <= 0 || after > lastId) return new Batch(lastId, List.of());
        List<Message> out = new ArrayList<>();
        for (Message m : kept)
            if (m.id() > after && groups.contains(m.group())) out.add(m);
        return new Batch(lastId, out);
    }

    private void trim(Instant now) {
        Instant oldest = now.minus(KEEP);
        while (!kept.isEmpty() && (kept.size() > MAX_KEPT || kept.peekFirst().at().isBefore(oldest))) kept.removeFirst();
    }
}
