package com.guild.app.discord.repository;

import com.guild.app.discord.entity.SellBlockMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SellBlockMessageRepository extends JpaRepository<SellBlockMessage, String> {

    /** A última mensagem lida (os ids do Discord crescem com o tempo): de onde retomar depois de um deploy. */
    Optional<SellBlockMessage> findFirstByOrderByCreatedAtDesc();
}
