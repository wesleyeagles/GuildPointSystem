package com.guild.app.dll.entity;

import java.util.Locale;
import java.util.Optional;

/**
 * Canal da DLL publicada. Cada DLL só pergunta pelo próprio canal na atualização automática, então a dos aliados
 * (allyinfo: só o mapa geral) nunca baixa a nossa e a nossa nunca baixa a deles.
 */
public final class DllChannel {
    public static final String CERBERUS = "cerberus";
    public static final String ALLYINFO = "allyinfo";

    private DllChannel() {}

    /** Canal conhecido (sem diferenciar maiúsculas); vazio/nulo = cerberus. */
    public static Optional<String> parse(String text) {
        if (text == null || text.isBlank()) return Optional.of(CERBERUS);
        String value = text.strip().toLowerCase(Locale.ROOT);
        return value.equals(CERBERUS) || value.equals(ALLYINFO) ? Optional.of(value) : Optional.empty();
    }

    /** Prefixo do User-Agent embutido na DLL do canal ("CerberusBags/1.83.0", "AllyInfo/1.0.0"). */
    public static String product(String channel) {
        return ALLYINFO.equals(channel) ? "AllyInfo" : "CerberusBags";
    }
}
