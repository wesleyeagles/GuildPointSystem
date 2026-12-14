package com.guild.app.dll.repository;

import com.guild.app.dll.dto.DllReleaseView;
import com.guild.app.dll.dto.DllUpdateManifest;
import com.guild.app.dll.entity.DllChannel;
import com.guild.app.dll.entity.DllRelease;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DllReleaseRepository extends JpaRepository<DllRelease, Long> {

    /** Versões de um canal ("cerberus" ou "allyinfo"), sem o arquivo: a lista e o aviso não precisam dos bytes. */
    @Query("""
            select new com.guild.app.dll.dto.DllReleaseView(r.id, r.version, r.notes, r.fileName, r.fileSize,
                    p.nickname, r.publishedAt, case when r.updateSha256 is not null then true else false end)
            from DllRelease r left join r.publishedBy p
            where r.channel = :channel
            order by r.publishedAt desc, r.id desc
            """)
    List<DllReleaseView> findViewsByChannel(@Param("channel") String channel);

    /** Versões da nossa DLL (cerberus). */
    default List<DllReleaseView> findAllViews() {
        return findViewsByChannel(DllChannel.CERBERUS);
    }

    /** Versões com atualização automática de um canal, mais recente primeiro (sem os bytes). */
    @Query("""
            select new com.guild.app.dll.dto.DllUpdateManifest(r.version, r.updateSha256, r.updateSignature,
                    r.updateSize)
            from DllRelease r
            where r.updateSha256 is not null and r.channel = :channel
            order by r.publishedAt desc, r.id desc
            """)
    List<DllUpdateManifest> findUpdateManifestsByChannel(@Param("channel") String channel);

    default List<DllUpdateManifest> findUpdateManifests() {
        return findUpdateManifestsByChannel(DllChannel.CERBERUS);
    }

    Optional<DllRelease> findByChannelAndVersion(String channel, String version);

    boolean existsByChannelAndVersion(String channel, String version);
}
