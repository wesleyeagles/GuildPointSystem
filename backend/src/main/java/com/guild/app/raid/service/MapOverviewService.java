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
        return Optional.of(out.toString());
    }

    private boolean leader(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return false;
        return members.findByGameCharacter(character.strip()).stream().anyMatch(m -> eligible(m) && m.getRole().isAtLeast(Role.ADMINISTRADOR));
    }

    private static boolean eligible(Member m) {
        return m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null && m.getSuspendedAt() == null;
    }
}
