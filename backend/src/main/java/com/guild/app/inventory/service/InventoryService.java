package com.guild.app.inventory.service;

import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.item.dto.ItemResponse;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Inventário do membro, lido pela DLL (1.69.0+) nas 5 bolsas do personagem. A DLL manda a cópia inteira quando muda
 * (no máximo uma por minuto) e o site guarda só a última. Quem vê é Administrador+ no perfil do membro.
 */
@Service
@RequiredArgsConstructor
public class InventoryService {
    public static final int BAGS = 5, SLOTS = 20, MAX_LINE = 200, MAX_ITEM = 64, MAX_QUANTITY = 9999;
    /** Código do item sem o prefixo da tabela: 3 letras + número em hexadecimal ("csa02" de iicsa02). */
    private static final Pattern CODE = Pattern.compile("[a-z]{3}[0-9a-f]{2}");

    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private Clock clock = Clock.systemUTC();

    /** Testes: relógio fixo. */
    public void useClock(Clock value) { clock = value; }

    /** Uma pilha das bolsas: bag 0..4, slot 0..19, como no jogo. */
    public record Stack(int bag, int slot, String item, String code, int quantity) {}

    /**
     * Linhas "bolsa TAB slot TAB quantidade TAB código TAB nome", uma por pilha; vazio = bolsas vazias. Vazio se
     * alguma linha não fecha: uma cópia pela metade mostraria itens que o membro tem como se não tivesse.
     */
    static Optional<List<Stack>> parse(String body) {
        List<Stack> out = new ArrayList<>();
        if (body == null || body.isBlank()) return Optional.of(out);
        Set<Integer> seen = new HashSet<>();
        for (String line : body.split("\n")) {
            if (line.isBlank()) continue;
            if (line.length() > MAX_LINE || out.size() >= BAGS * SLOTS) return Optional.empty();
            String[] f = line.split("\t", -1);
            if (f.length != 5) return Optional.empty();
            int bag, slot, quantity;
            try {
                bag = Integer.parseInt(f[0]);
                slot = Integer.parseInt(f[1]);
                quantity = Integer.parseInt(f[2]);
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
            String code = f[3].strip();
            String item = f[4].strip();
            if (bag < 0 || bag >= BAGS || slot < 0 || slot >= SLOTS || quantity < 1 || quantity > MAX_QUANTITY)
                return Optional.empty();
            if (item.isEmpty() || item.length() > MAX_ITEM || item.chars().anyMatch(c -> c < 0x20)) return Optional.empty();
            if (!code.isEmpty() && !CODE.matcher(code).matches()) return Optional.empty();
            if (!seen.add(bag * SLOTS + slot)) return Optional.empty();
            out.add(new Stack(bag, slot, item, code.isEmpty() ? null : code, quantity));
        }
        return Optional.of(out);
    }

    private Optional<Member> member(String character) {
        if (character == null || character.isBlank() || character.length() > 32) return Optional.empty();
        return members.findByGameCharacter(character.strip()).stream()
            .filter(m -> m.getStatus() == MemberStatus.APROVADO && m.getDeletedAt() == null)
            .findFirst();
    }

    /** Cópia das bolsas mandada pela DLL de {@code character}; 403 se não é de membro aprovado, 400 se não fecha. */
    @Transactional
    public int ingest(String character, String body) {
        Member member = member(character)
            .orElseThrow(() -> new AppException("Personagem sem conta aprovada.", HttpStatus.FORBIDDEN));
        List<Stack> stacks = parse(body)
            .orElseThrow(() -> new AppException("Inventário inválido.", HttpStatus.BAD_REQUEST));
        long id = member.getId();
        jdbc.update("""
            INSERT INTO member_inventory(member_id,"character",updated_at) VALUES(?,?,?)
            ON CONFLICT (member_id) DO UPDATE SET "character"=EXCLUDED."character", updated_at=EXCLUDED.updated_at""",
            id, character.strip(), Timestamp.from(clock.instant()));
        jdbc.update("DELETE FROM member_inventory_item WHERE member_id=?", id);
        jdbc.batchUpdate("INSERT INTO member_inventory_item(member_id,bag,slot,item,code,quantity) VALUES(?,?,?,?,?,?)",
            stacks, 100, (ps, s) -> {
                ps.setLong(1, id);
                ps.setInt(2, s.bag());
                ps.setInt(3, s.slot());
                ps.setString(4, s.item());
                ps.setString(5, s.code());
                ps.setInt(6, s.quantity());
            });
        return stacks.size();
    }

    public record Slot(int bag, int slot, String item, int quantity, ItemResponse.GameIcon gameIcon) {}

    /** {@code character}/{@code updatedAt} nulos = a DLL deste membro ainda não mandou as bolsas. */
    public record Inventory(String character, Instant updatedAt, List<Slot> items) {}

    @Transactional(readOnly = true)
    public Inventory get(long memberId) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        List<Inventory> head = jdbc.query("SELECT \"character\",updated_at FROM member_inventory WHERE member_id=?",
            (r, i) -> new Inventory(r.getString(1), r.getTimestamp(2).toInstant(), List.of()), memberId);
        if (head.isEmpty()) return new Inventory(null, null, List.of());
        List<Stack> stacks = jdbc.query("""
            SELECT bag,slot,item,code,quantity FROM member_inventory_item WHERE member_id=? ORDER BY bag,slot""",
            (r, i) -> new Stack(r.getInt(1), r.getInt(2), r.getString(3), r.getString(4), r.getInt(5)), memberId);
        Map<String, ItemResponse.GameIcon> icons = icons(stacks);
        List<Slot> items = stacks.stream()
            .map(s -> new Slot(s.bag(), s.slot(), s.item(), s.quantity(), icons.get(key(s))))
            .toList();
        return new Inventory(head.get(0).character(), head.get(0).updatedAt(), items);
    }

    private static String key(Stack s) {
        return s.item().toLowerCase(Locale.ROOT) + "|" + (s.code() == null ? "" : s.code());
    }

    private record Candidate(String name, String gameCode, ItemResponse.GameIcon icon) {}

    /**
     * Ícone do catálogo de cada pilha: pelo nome (o do código, se houver mais de um com o mesmo nome); sem nome igual,
     * pelo código quando só um item do catálogo tem esse código.
     */
    private Map<String, ItemResponse.GameIcon> icons(List<Stack> stacks) {
        Map<String, ItemResponse.GameIcon> out = new HashMap<>();
        if (stacks.isEmpty()) return out;
        String[] names = stacks.stream().map(s -> s.item().toLowerCase(Locale.ROOT)).distinct().toArray(String[]::new);
        Map<String, List<Candidate>> byName = new HashMap<>();
        for (Candidate c : candidates("lower(name) = ANY(?)", names))
            byName.computeIfAbsent(c.name().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(c);
        List<Stack> missing = new ArrayList<>();
        for (Stack s : stacks) {
            List<Candidate> list = byName.get(s.item().toLowerCase(Locale.ROOT));
            if (list == null) { if (s.code() != null) missing.add(s); continue; }
            Candidate pick = list.stream().filter(c -> s.code() != null && c.gameCode().endsWith(s.code())).findFirst()
                .orElse(list.get(0));
            out.put(key(s), pick.icon());
        }
        if (missing.isEmpty()) return out;
        String[] codes = missing.stream().map(Stack::code).distinct().toArray(String[]::new);
        Map<String, List<Candidate>> byCode = new HashMap<>();
        for (Candidate c : candidates("length(game_code)=7 AND right(game_code,5) = ANY(?)", codes))
            byCode.computeIfAbsent(c.gameCode().substring(2), k -> new ArrayList<>()).add(c);
        for (Stack s : missing) {
            List<Candidate> list = byCode.get(s.code());
            if (list != null && list.size() == 1) out.put(key(s), list.get(0).icon());
        }
        return out;
    }

    private List<Candidate> candidates(String where, String[] values) {
        return jdbc.query(con -> {
            var ps = con.prepareStatement("""
                SELECT category,game_index,game_code,name,icon_id,sprite_sheet,sprite_cols FROM game_lua_item
                WHERE\s""" + where + " ORDER BY id");
            ps.setArray(1, con.createArrayOf("text", values));
            return ps;
        }, (r, i) -> new Candidate(r.getString("name"), r.getString("game_code"), new ItemResponse.GameIcon(
            r.getString("category"), r.getInt("game_index"), r.getString("game_code"), r.getInt("icon_id"),
            r.getString("sprite_sheet"), r.getInt("sprite_cols"))));
    }
}
