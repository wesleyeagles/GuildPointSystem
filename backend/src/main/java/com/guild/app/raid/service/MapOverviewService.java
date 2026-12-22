package com.guild.app.raid.service;

import com.guild.app.ally.service.AllyLiveService;
import com.guild.app.ally.service.MapOverviewViewerService;
import com.guild.app.ally.service.PbLiveService;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.enemy.service.EnemyRadarService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Janela de mapas da DLL (1.83.0), só para personagem de Líder/Administrador: escolhe qualquer mapa e vê os membros
 * (pontos verdes) e os inimigos do radar (vermelhos) dele, não só os do mapa em que está. Pelo nome do personagem, como
 * os outros envios da DLL. Texto, uma linha por item:
 *   "M<TAB>mapa<TAB>minX<TAB>minZ<TAB>maxX<TAB>maxZ"  limites que alguma DLL já enviou (game_map_bounds: cobre o Elan
 *                                                      novo, cujo .bsp é criptografado);
 *   "G"/"B" como no fx=5 (membros no ar e bandeiras da guild);
 *   "X<TAB>nick<TAB>guild<TAB>mapa,x,z<TAB>idade<TAB>quem viu"  inimigos vistos nos últimos 10 min.
 * Com v=2 (DLL 1.84.0+ e allyinfo; a 1.83.0 recusaria linha desconhecida):
 *   "A<TAB>nick<TAB>guild<TAB>mapa,x,z<TAB>idade"  aliados com a DLL allyinfo (AllyLiveService);
 *   "P<TAB>nome<TAB>mapa,x,z<TAB>hp<TAB>idade<TAB>morto"  vida dos PBs agora (PbLiveService).
 * Quem vê: Líder/Administrador (sempre) e os personagens da lista do Admin (MapOverviewViewerService).
 * Tudo vem da memória, exceto os limites.
 */
@Service
@RequiredArgsConstructor
public class MapOverviewService {
    private final MemberRepository members;
    private final RaidLiveService live;
    private final EnemyRadarService enemies;
    private final JdbcTemplate jdbc;
    private final MapOverviewViewerService viewers;
    private final AllyLiveService allies;
    private final PbLiveService pbs;

    public Optional<String> forGame(String character) {
        return forGame(character, 1);
    }

    /** Vazio = o personagem não é de Líder/Administrador aprovado nem está na lista (403). */
    public Optional<String> forGame(String character, int version) {
        if (!leader(character) && !viewers.isViewer(character)) return Optional.empty();
        var out = new StringBuilder();
        jdbc.query("SELECT map_code,min_x,min_z,max_x,max_z FROM game_map_bounds ORDER BY map_code", r -> {
            out.append("M\t").append(r.getInt(1)).append('\t').append(r.getInt(2)).append('\t').append(r.getInt(3))
                .append('\t').append(r.getInt(4)).append('\t').append(r.getInt(5)).append('\n');
        });
        out.append(live.guildOverviewLines()).append(enemies.overviewLines());
        if (version >= 2) out.append(allies.overviewLines()).append(pbs.overviewLines());
        if (version >= 3) out.append(enemies.highlightLines());  // inimigos em destaque (DLL 1.89.0 / allyinfo 1.3.0)
        return Optional.of(out.toString());
    }

    private final java.util.Map<String, Long> allowedUntil = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Mesma conferência do forGame. A lista do Admin já fica em memória (tirar alguém vale na hora); só o Líder/Admin
     * (banco) fica guardado 30 s, porque a vida dos PBs pergunta várias vezes por segundo.
     */
    public boolean canView(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return false;
        if (viewers.isViewer(character)) return true;
        String key = character.strip().toLowerCase(java.util.Locale.ROOT);
        long now = System.currentTimeMillis();
        Long until = allowedUntil.get(key);
        if (until != null && until > now) return true;
        if (!leader(character)) return false;
        if (allowedUntil.size() > 500) allowedUntil.clear();
        allowedUntil.put(key, now + 30_000);
        return true;
    }

    private final java.util.Map<String, Long> moderatorUntil = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Pontos vermelhos no mapa M (linhas "X" do status): quem vê o Mapa Geral e também o Moderador (22/12). O Mapa
     * Geral continua só Líder/Admin e a lista do Admin. O Moderador fica guardado 30 s, como o Líder/Admin.
     */
    public boolean seesEnemyDots(String character) {
        if (canView(character)) return true;
        if (character == null || character.isBlank() || character.length() > 32) return false;
        String key = character.strip().toLowerCase(java.util.Locale.ROOT);
        long now = System.currentTimeMillis();
        Long until = moderatorUntil.get(key);
        if (until != null && until > now) return true;
        boolean moderator = members.findByGameCharacter(character.strip()).stream()
            .anyMatch(m -> eligible(m) && m.getRole().isAtLeast(Role.MODERADOR));
        if (!moderator) return false;
        if (moderatorUntil.size() > 500) moderatorUntil.clear();
        moderatorUntil.put(key, now + 30_000);
        return true;
    }

    private boolean leader(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return false;
        return members.findByGameCharacter(character.strip()).stream().anyMatch(m -> eligible(m) && m.getRole().isAtLeast(Role.ADMINISTRADOR));
    }

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }
}
