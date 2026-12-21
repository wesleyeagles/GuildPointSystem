package com.guild.app.log.repository;

import com.guild.app.log.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {

    /** Lista filtrada da aba Logs (tipo, evento, player). */
    @Override
    @EntityGraph(attributePaths = {"actor", "target"})
    Page<AuditLog> findAll(Specification<AuditLog> spec, Pageable pageable);

    /** Nomes de evento (objetivo) que aparecem nos logs, para o filtro "Evento". */
    @Query(value = "SELECT DISTINCT payload->>'objectiveName' AS name FROM audit_log "
            + "WHERE payload->>'objectiveName' IS NOT NULL ORDER BY name", nativeQuery = true)
    List<String> findObjectiveNames();

    /** Último Discord do membro antes da exclusão: troca pelo perfil, senão o do cadastro. */
    @Query(value = "SELECT v FROM ("
            + " SELECT payload->>'newValue' AS v, id FROM audit_log WHERE target_id = :memberId"
            + "   AND type = 'PROFILE_UPDATED' AND payload->>'field' = 'discord'"
            + " UNION ALL"
            + " SELECT payload->>'discordId' AS v, id FROM audit_log WHERE target_id = :memberId"
            + "   AND type = 'MEMBER_REGISTERED' AND payload->>'discordId' IS NOT NULL"
            + ") t ORDER BY id DESC LIMIT 1", nativeQuery = true)
    Optional<String> findLastDiscordIdOf(@Param("memberId") Long memberId);

    /** E-mail do cadastro (login com senha). */
    @Query(value = "SELECT payload->>'email' FROM audit_log WHERE target_id = :memberId"
            + " AND type = 'MEMBER_REGISTERED' AND payload->>'email' IS NOT NULL ORDER BY id DESC LIMIT 1",
            nativeQuery = true)
    Optional<String> findRegisteredEmailOf(@Param("memberId") Long memberId);
}
