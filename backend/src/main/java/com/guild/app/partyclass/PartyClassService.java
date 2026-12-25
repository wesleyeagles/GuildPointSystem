package com.guild.app.partyclass;

import com.guild.app.characterstatus.entity.CharacterStatus;
import com.guild.app.characterstatus.repository.CharacterStatusRepository;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Classe de cada integrante da PT, para a DLL desenhar o icone na janela de PT do jogo (o servidor do jogo nao manda
 * a classe dos outros). Vale a classe que a DLL do proprio integrante leu do jogo; sem ela, a do perfil no site.
 * Quem nao e do site fica fora da resposta.
 */
@Service
@RequiredArgsConstructor
public class PartyClassService {
    static final int MAX_MEMBERS = 8;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_-]{2,16}");

    private final MemberRepository members;
    private final CharacterStatusRepository statuses;

    /** Uma linha "nick&lt;TAB&gt;classe" por integrante conhecido, com o nick como veio no pedido (separados por virgula). */
    @Transactional(readOnly = true)
    public String classes(String character, String nicks) {
        if (character == null || !NICK.matcher(character.strip()).matches())
            throw new AppException("Personagem inválido.", HttpStatus.BAD_REQUEST);
        if (members.findByGameCharacter(character.strip()).stream().noneMatch(PartyClassService::eligible))
            throw new AppException("Personagem não é de membro aprovado.", HttpStatus.FORBIDDEN);
        List<String> asked = Arrays.stream((nicks == null ? "" : nicks).split(",")).map(String::strip)
                .filter(n -> NICK.matcher(n).matches()).distinct().limit(MAX_MEMBERS).toList();
        StringBuilder out = new StringBuilder();
        for (String nick : asked) {
            String name = classOf(nick);
            if (name != null) out.append(nick).append('\t').append(name).append('\n');
        }
        return out.toString();
    }

    private String classOf(String nick) {
        List<Member> owners = members.findByGameCharacter(nick).stream().filter(PartyClassService::eligible).toList();
        if (owners.isEmpty()) return null;
        return statuses.findFirstByCharacterNameIgnoreCaseAndGameClassIsNotNullOrderByUpdatedAtDesc(nick)
                .map(CharacterStatus::getGameClass)
                .orElseGet(() -> owners.stream().filter(m -> m.getCharacterClass() != null)
                        .map(m -> m.getCharacterClass().getName()).findFirst().orElse(null));
    }

    private static boolean eligible(Member member) {
        return member.getStatus() == MemberStatus.APROVADO && member.isProfileComplete()
                && member.getDeletedAt() == null && member.getSuspendedAt() == null;
    }
}
