package com.guild.app.discord.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Uma mensagem do canal "bloqueio-de-contas" que o bot já leu (status APPLIED, REJECTED, IGNORED ou ERROR). */
@Entity
@Table(name = "discord_sell_block_message")
@Getter
@Setter
@NoArgsConstructor
public class SellBlockMessage {

    @Id
    @Column(name = "message_id", length = 32)
    private String messageId;

    @Column(name = "author_discord_id", length = 32, nullable = false)
    private String authorDiscordId;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(columnDefinition = "TEXT")
    private String detail;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public SellBlockMessage(String messageId, String authorDiscordId, String status, String detail) {
        this.messageId = messageId;
        this.authorDiscordId = authorDiscordId;
        this.status = status;
        this.detail = detail;
    }
}
