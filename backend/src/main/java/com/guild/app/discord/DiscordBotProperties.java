package com.guild.app.discord;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@Getter
@Setter
@ConfigurationProperties(prefix = "guild.discord.bot")
public class DiscordBotProperties {

    /** Bot token from the Developer Portal; blank disables the member list. */
    private String token = "";

    /** Server to read; blank = first server the bot is in. */
    private String guildId = "";

    /** Dedicated, category-synced channel; empty disables party calls. */
    private String partyChannelId = "";

    /** Role names shown in the list, in display order (a member goes under the first one they have). */
    private List<String> roles = List.of("Leader", "Cerberus");

    /**
     * Canal "bloqueio-de-contas": o bot lê as prints e bloqueia a conta para venda. Vazio desliga.
     * Precisa do intent privilegiado Message Content ligado no Developer Portal: sem ele o login do bot falha.
     */
    private String sellBlockChannelId = "";

    /** Guilds aceitas na print (o "I" maiúsculo no lugar do "l" é a outra guild da aliança). */
    private List<String> sellBlockGuilds = List.of("BlackLisT", "BIackLisT");

    public boolean isSellBlockEnabled() {
        return isEnabled() && sellBlockChannelId != null && !sellBlockChannelId.isBlank();
    }

    public boolean isEnabled() {
        return token != null && !token.isBlank();
    }
}
