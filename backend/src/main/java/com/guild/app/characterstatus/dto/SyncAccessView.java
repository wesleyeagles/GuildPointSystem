package com.guild.app.characterstatus.dto;

import java.time.Instant;

/**
 * Situacao da sincronizacao DLL do membro logado.
 *
 * @param synced         enviou dados do jogo dentro da janela (ex.: ultimas 24 horas)
 * @param lastSyncAt     ultimo envio de qualquer personagem (null = nunca)
 * @param deadline       a partir de quando o acesso exige estar sincronizado
 * @param newAccount     prazo vem do cadastro (contas criadas depois do prazo geral)
 * @param blocked        prazo passou e nao esta sincronizado: o site recusa as requisicoes
 * @param windowDays     tamanho da janela de "recente", em dias inteiros (0 se menor que um dia)
 * @param windowHours    tamanho da janela em horas (o texto do site usa este)
 * @param dllVersion     versao da DLL no ultimo envio (null = nunca ou cliente sem versao)
 * @param latestDllVersion versao mais recente publicada no site (null = nenhuma)
 * @param dllOutdated    sincroniza, mas com versao anterior a mais recente (so aviso, nao bloqueia)
 * @param dllReleasesBehind quantas versoes publicadas sao mais novas que a dele (0 = em dia)
 * @param minDllVersion  versao minima para entrar no site
 * @param dllTooOld      sincroniza, mas com versao abaixo da minima: o site recusa as requisicoes
 * @param exempt         Lider: nao precisa sincronizar dentro da janela (sem aviso nem bloqueio)
 */
public record SyncAccessView(
        boolean synced,
        Instant lastSyncAt,
        Instant deadline,
        boolean newAccount,
        boolean blocked,
        long windowDays,
        long windowHours,
        String dllVersion,
        String latestDllVersion,
        boolean dllOutdated,
        int dllReleasesBehind,
        String minDllVersion,
        boolean dllTooOld,
        boolean exempt
) {}
