package com.guild.app.websocket;

import com.guild.app.log.dto.AuditLogResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Every publish issued inside a transaction is deferred until after commit, so clients never
 * receive state that is rolled back or that a follow-up REST read cannot see yet.
 */
@Component
@RequiredArgsConstructor
public class WebSocketPublisher {

    private final SimpMessagingTemplate messagingTemplate;

    public void publishLog(AuditLogResponse log) {
        send("/topic/logs", log);
    }

    /** Nova versao da DLL publicada: o site avisa todo mundo. */
    public void publishDllRelease(Object payload) {
        send("/topic/dll-release", payload);
    }

    public void publishEquipmentChanged() {
        send("/topic/equipment", Map.of("changed", true));
    }

    public void publishResourcesChanged(int map) {
        send("/topic/resources/" + map, Map.of("changed", true));
    }

    public void publishQuestChanged(Long memberId) {
        send("/topic/quests/member/" + memberId, Map.of("changed", true));
    }
    public void publishQuestCatalogChanged() { send("/topic/quests/catalog",Map.of("changed",true)); }
    public void publishEquipmentCatalogChanged() {
        send("/topic/equipment", Map.of("changed", true, "catalogChanged", true));
    }

    public void publishEvent(Object payload) {
        send("/topic/events", payload);
    }

    public void publishAuction(Long auctionId, Object payload) {
        send("/topic/auctions/" + auctionId, payload);
    }

    /** Members with this auction open (presence), for the list next to its chat. */
    public void publishAuctionViewers(Long auctionId, Object payload) {
        send("/topic/auctions/" + auctionId + "/viewers", payload);
    }

    /** Só para quem tinha o maior lance e foi superado. */
    public void publishAuctionOutbid(Long memberId, Object payload) {
        send("/topic/auctions/outbid/" + memberId, payload);
    }

    public void publishAuctionList(Object payload) {
        send("/topic/auctions", payload);
    }

    public void publishPointsUpdate(Long memberId, Map<String, Object> payload) {
        send("/topic/points/" + memberId, payload);
    }

    /** Payload computed lazily after commit (e.g. balances that depend on committed rows). */
    public void publishPointsUpdate(Long memberId, Supplier<Map<String, Object>> payload) {
        afterCommit(() -> messagingTemplate.convertAndSend("/topic/points/" + memberId, payload.get()));
    }

    public void publishToUser(String user, String destination, Object payload) {
        afterCommit(() -> messagingTemplate.convertAndSendToUser(user, destination, payload));
    }

    public void publishPartyBoard(Object payload) {
        send("/topic/parties", payload);
    }

    public void publishPartyMemberNotice(Long memberId, Object payload) {
        send("/topic/parties/member/" + memberId, payload);
    }

    /** Alguma raid mudou: o site busca a lista de novo. */
    public void publishRaids() {
        send("/topic/raids", Map.of("changed", true));
    }

    /** HP/FP/SP ao vivo dos integrantes de uma raid (enviados pela DLL de cada um). */
    public void publishRaidLive(Long raidId, Object payload) {
        send("/topic/raids/" + raidId + "/live", payload);
    }

    /** O mesmo com os integrantes ocultos, só para quem gerencia a raid. */
    public void publishRaidLiveAll(Long raidId, Object payload) {
        send("/topic/raids/" + raidId + "/live/all", payload);
    }

    /** Account-level notices for one member (e.g. ACCOUNT_DELETED → the client logs out). */
    public void publishAccountNotice(Long memberId, Object payload) {
        send("/topic/account/" + memberId, payload);
    }

    /** Novo aviso guardado para o membro (ex.: reembolso de leilão): o site busca e abre a janela. */
    public void publishMemberNotice(Long memberId, Object payload) {
        send("/topic/notices/" + memberId, payload);
    }

    public void publishNews(Object payload) {
        send("/topic/news", payload);
    }

    /** Frases da guild: criada, editada, excluída ou voto mudou. */
    public void publishPhrasesChanged() {
        send("/topic/phrases", Map.of("changed", true));
    }

    public void publishRotationChanged() { send("/topic/rotation", java.util.Map.of("changed",true)); }

    public void publishDonations(Object payload) {
        send("/topic/donations", payload);
    }

    /** Leadership-only topic (guarded in {@link WebSocketAuthInterceptor}). */
    public void publishPresence(Object payload) {
        send("/topic/presence", payload);
    }

    /** Moderation-only topic (guarded in {@link WebSocketAuthInterceptor}): the pending-approval queue changed. */
    public void publishApprovals(Object payload) {
        send("/topic/approvals", payload);
    }

    public void publishScheduleAlert(Object payload) {
        send("/topic/schedule", payload);
    }

    /** Guild emojis were added or removed: clients refetch the list. */
    public void publishEmojis(Object payload) {
        send("/topic/emojis", payload);
    }

    public void publishDiscordMembers(Object payload) {
        send("/topic/discord/members", payload);
    }

    /** Status de personagem (level/EXP) recebido do cliente: a dashboard atualiza sozinha. */
    public void publishCharacterStatus(Object payload) {
        send("/topic/character-status", payload);
    }

    private void send(String destination, Object payload) {
        afterCommit(() -> messagingTemplate.convertAndSend(destination, payload));
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
