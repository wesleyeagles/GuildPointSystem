package com.guild.app.worngear;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pecas vestidas para a janela "Equipamentos" da DLL. Cada DLL manda as do proprio personagem quando mudam; quem le e
 * qualquer membro aprovado, a mesma regra do quadro de equipamentos do site. O conteudo (tabela, registro e upgrade)
 * so faz sentido para o cliente do jogo, que mostra o icone e o tooltip dele: aqui so se confere o formato.
 */
@Service
@RequiredArgsConstructor
public class WornGearService {
    static final int POSITIONS = 12;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_-]{2,16}");
    /** posicao, tabela, registro, upgrade (hexadecimal) e icone. */
    private static final Pattern LINE = Pattern.compile("(\\d{1,2}) \\d{1,2} \\d{1,6} [0-9A-F]{1,8} \\d{1,5}");

    private final MemberRepository members;
    private final JdbcTemplate jdbc;

    /** Copia inteira das pecas de {@code character}; corpo vazio = sem nada vestido. */
    @Transactional
    public void save(String character, String body) {
        String key = member(character, HttpStatus.FORBIDDEN);
        String items = body == null ? "" : body.strip();
        Set<String> seen = new HashSet<>();
        if (!items.isEmpty()) for (String line : items.split("\n", -1)) {
            Matcher m = LINE.matcher(line);
            if (!m.matches() || Integer.parseInt(m.group(1)) >= POSITIONS || !seen.add(m.group(1)))
                throw new AppException("Equipamento inválido.", HttpStatus.BAD_REQUEST);
        }
        jdbc.update("""
            INSERT INTO worn_gear(character_key,items,updated_at) VALUES(?,?,now())
            ON CONFLICT (character_key) DO UPDATE SET items=EXCLUDED.items, updated_at=EXCLUDED.updated_at""", key, items);
    }

    /** Pecas de {@code nick} para {@code character}; 404 = nao e membro ou a DLL dele ainda nao mandou. */
    @Transactional(readOnly = true)
    public String get(String character, String nick) {
        member(character, HttpStatus.FORBIDDEN);
        List<String> items = jdbc.queryForList("SELECT items FROM worn_gear WHERE character_key=?", String.class,
                member(nick, HttpStatus.NOT_FOUND));
        if (items.isEmpty()) throw new AppException("Sem equipamento deste jogador.", HttpStatus.NOT_FOUND);
        return items.getFirst();
    }

    private String member(String nick, HttpStatus missing) {
        if (nick == null || !NICK.matcher(nick.strip()).matches())
            throw new AppException("Personagem inválido.", HttpStatus.BAD_REQUEST);
        if (members.findByGameCharacter(nick.strip()).stream().noneMatch(m -> m.getStatus() == MemberStatus.APROVADO
                && m.isProfileComplete() && m.getDeletedAt() == null && m.getSuspendedAt() == null))
            throw new AppException("Personagem não é de membro aprovado.", missing);
        return nick.strip().toLowerCase(Locale.ROOT);
    }
}
