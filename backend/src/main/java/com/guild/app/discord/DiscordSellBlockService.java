package com.guild.app.discord;

import com.guild.app.discord.entity.SellBlockMessage;
import com.guild.app.discord.repository.SellBlockMessageRepository;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.member.service.MemberService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Canal "bloqueio-de-contas": quando alguém manda a print da aba Characters do site da Cerberus, o bot lê o
 * personagem, a guild e a data do bloqueio e bloqueia a conta para venda no site até essa data.
 * O membro é o do nick na print (não precisa ser quem mandou). Responde na própria mensagem com ✅ (aplicado)
 * ou ❌ (motivo), e ⚠️ quando não conseguiu ler.
 * Uma fila de uma thread só: as prints são lidas em ordem, sem prender o gateway do Discord.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DiscordSellBlockService {

    /** Mensagem nova no canal de bloqueio (repassada pelo {@link DiscordMemberService}). */
    public record Post(Message message) {}

    /** O bot conectou: lê o que chegou no canal enquanto estava fora do ar. */
    public record Connected(JDA jda) {}

    static final String APPLIED = "APPLIED", REJECTED = "REJECTED", IGNORED = "IGNORED", ERROR = "ERROR";

    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    /** A API aceita até 5 MB por imagem; acima disto pede a prévia reduzida ao Discord. */
    private static final int MAX_IMAGE_BYTES = 3_500_000;
    private static final int RESIZED_WIDTH = 1600;

    private final DiscordBotProperties properties;
    private final SellBlockScreenshotReader reader;
    private final SellBlockMessageRepository messages;
    private final MemberRepository memberRepository;
    private final MemberService memberService;

    private final ExecutorService queue = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "discord-sell-block");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    void stop() {
        queue.shutdownNow();
    }

    @EventListener
    public void onPost(Post post) {
        if (!ready()) return;
        queue.submit(() -> handle(post.message()));
    }

    @EventListener
    public void onConnected(Connected connected) {
        if (!ready()) return;
        queue.submit(() -> catchUp(connected.jda()));
    }

    private boolean ready() {
        if (!reader.isEnabled()) {
            log.warn("Canal de bloqueio configurado, mas ANTHROPIC_API_KEY está vazia: prints não serão lidas");
            return false;
        }
        return properties.isSellBlockEnabled();
    }

    /** Depois de um deploy: as mensagens que chegaram depois da última lida. Sem nenhuma lida ainda, começa do zero. */
    private void catchUp(JDA jda) {
        try {
            var last = messages.findFirstByOrderByCreatedAtDesc();
            if (last.isEmpty()) return;
            var channel = jda.getTextChannelById(properties.getSellBlockChannelId());
            if (channel == null) {
                log.warn("Canal de bloqueio {} não encontrado", properties.getSellBlockChannelId());
                return;
            }
            List<Message> missed = new ArrayList<>(
                    channel.getHistoryAfter(last.get().getMessageId(), 100).complete().getRetrievedHistory());
            missed.sort((a, b) -> Long.compare(a.getIdLong(), b.getIdLong()));
            if (!missed.isEmpty()) log.info("Bloqueio de contas: {} mensagem(ns) enquanto o bot estava fora", missed.size());
            missed.forEach(this::handle);
        } catch (Exception e) {
            log.warn("Bloqueio de contas: falha ao ler mensagens perdidas: {}", e.getMessage());
        }
    }

    void handle(Message message) {
        try {
            if (message.getAuthor().isBot() || messages.existsById(message.getId())) return;
            var images = message.getAttachments().stream().filter(Message.Attachment::isImage).toList();
            if (images.isEmpty()) return;

            String authorId = message.getAuthor().getId();
            // Só para o log mostrar quem mandou; sem conta ligada, o log mostra "System".
            Long actorId = memberRepository.findByDiscordId(authorId)
                    .filter(m -> m.getDeletedAt() == null).map(Member::getId).orElse(null);

            List<SellBlockScreenshotReader.Row> rows = new ArrayList<>();
            boolean anyTable = false;
            for (var image : images) {
                var reading = reader.read(download(image));
                if (reading.characterTable()) {
                    anyTable = true;
                    if (reading.rows() != null) rows.addAll(reading.rows());
                }
            }
            if (!anyTable || rows.isEmpty()) {
                finish(message, authorId, IGNORED, "❌",
                        "Não reconheci a tabela **Characters** do site da Cerberus nessa imagem.");
                return;
            }

            var decision = SellBlockDecision.decide(rows, properties.getSellBlockGuilds(),
                    LocalDate.now(BRASILIA), this::accountsFor);
            String url = message.getJumpUrl();
            Map<String, LocalDate> applied = new LinkedHashMap<>();
            for (var target : decision.targets()) {
                LocalDate effective = memberService.applySellBlockFromDiscord(target.member().getId(), target.until(),
                        actorId, Map.of("character", target.character(), "messageUrl", url,
                                "discordAuthor", message.getAuthor().getName()));
                applied.merge(target.member().getNickname(), effective, (a, b) -> a.isAfter(b) ? a : b);
            }

            List<String> lines = new ArrayList<>();
            applied.forEach((nick, until) -> lines.add("✅ **" + nick + "** bloqueada para venda até " + until.format(BR)));
            decision.problems().forEach(p -> lines.add("❌ " + p));
            finish(message, authorId, applied.isEmpty() ? REJECTED : APPLIED, applied.isEmpty() ? "❌" : "✅",
                    String.join("\n", lines));
        } catch (Exception e) {
            log.warn("Bloqueio de contas: falha na mensagem {}: {}", message.getId(), e.getMessage(), e);
            finish(message, message.getAuthor().getId(), ERROR, "⚠️",
                    "Não consegui ler essa print agora. Um Admin precisa registrar o bloqueio no site.");
        }
    }

    /**
     * Contas do site com o nick da print: igual sem diferenciar caixa; se nenhuma, igual depois de
     * {@link SellBlockDecision#normalize} (a leitura pode trocar I/l, 0/O ou juntar/separar palavras).
     */
    private List<Member> accountsFor(String character) {
        var exact = memberRepository.findByGameCharacter(character);
        if (!exact.isEmpty()) return exact;
        String key = SellBlockDecision.normalize(character);
        return memberRepository.findAll().stream()
                .filter(m -> m.getStatus() != com.guild.app.common.enums.MemberStatus.EXCLUIDO)
                .filter(m -> SellBlockDecision.normalize(m.getNickname()).equals(key))
                .toList();
    }

    private byte[] download(Message.Attachment image) throws Exception {
        boolean big = image.getSize() > MAX_IMAGE_BYTES && image.getWidth() > 0 && image.getHeight() > 0;
        var future = big
                ? image.getProxy().download(RESIZED_WIDTH,
                        Math.max(1, image.getHeight() * RESIZED_WIDTH / image.getWidth()))
                : image.getProxy().download();
        try (InputStream in = future.get(30, TimeUnit.SECONDS)) {
            return in.readAllBytes();
        }
    }

    private void finish(Message message, String authorId, String status, String emoji, String reply) {
        try {
            messages.save(new SellBlockMessage(message.getId(), authorId, status, reply));
        } catch (Exception e) {
            log.warn("Bloqueio de contas: não salvou a mensagem {}: {}", message.getId(), e.getMessage());
        }
        message.addReaction(Emoji.fromUnicode(emoji)).queue(null, e -> log.debug("reação falhou: {}", e.getMessage()));
        message.reply(reply).mentionRepliedUser(false)
                .queue(null, e -> log.warn("Bloqueio de contas: resposta falhou: {}", e.getMessage()));
    }
}
