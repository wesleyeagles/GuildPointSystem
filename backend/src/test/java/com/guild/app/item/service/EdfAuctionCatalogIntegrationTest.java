package com.guild.app.item.service;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.member.entity.Member;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EdfAuctionCatalogIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired ItemService service;
    @Autowired jakarta.persistence.EntityManager entities;

    void login(Role role) {
        var member = new Member();
        member.setRole(role);
        var principal = new MemberPrincipal(member);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities()));
    }
    void applyAgain() {
        var connection = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V147__auction_edf_variants.sql"));
        } finally { DataSourceUtils.releaseConnection(connection, dataSource); }
    }
    void applyIconRepair() {
        var connection = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V148__item_icon_reference.sql"));
        } finally { DataSourceUtils.releaseConnection(connection, dataSource); }
    }
    long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void repairsOnlyMissingIconWithoutDuplicatingOrChangingStats() {
        var before = jdbc.queryForMap("SELECT * FROM game_lua_item WHERE game_code='iwluq47'");
        var itemBefore = jdbc.queryForMap("SELECT * FROM item WHERE game_code='iwluq47'");
        var statsBefore = jdbc.queryForMap("SELECT * FROM item_weapon WHERE item_id=?", itemBefore.get("id"));
        long references = count("game_lua_item");
        jdbc.update("UPDATE game_lua_item SET game_code='IWLUQ47',icon_id=0,sprite_sheet='   ' WHERE id=?", before.get("id"));
        applyIconRepair();
        applyIconRepair();
        var after = jdbc.queryForMap("SELECT * FROM game_lua_item WHERE id=?", before.get("id"));
        assertEquals(148, after.get("icon_id"));
        assertEquals("/sprites/weapon.png", after.get("sprite_sheet"));
        assertEquals(32, after.get("sprite_cols"));
        for (var key : before.keySet()) {
            if (!java.util.Set.of("game_code", "icon_id", "sprite_sheet", "sprite_cols").contains(key))
                assertEquals(before.get(key), after.get(key), key);
        }
        assertEquals(references, count("game_lua_item"));
        assertEquals(itemBefore, jdbc.queryForMap("SELECT * FROM item WHERE id=?", itemBefore.get("id")));
        assertEquals(statsBefore, jdbc.queryForMap("SELECT * FROM item_weapon WHERE item_id=?", itemBefore.get("id")));
        jdbc.update("UPDATE game_lua_item SET icon_id=42,sprite_sheet='/uploads/manual.png' WHERE id=?", before.get("id"));
        applyIconRepair();
        assertEquals("/uploads/manual.png", jdbc.queryForObject("SELECT sprite_sheet FROM game_lua_item WHERE id=?", String.class, before.get("id")));
        assertEquals(42, jdbc.queryForObject("SELECT icon_id FROM game_lua_item WHERE id=?", Integer.class, before.get("id")));
    }

    @Test void variantIsAvailableToAuctionWithRealStatsAndUnchangedAccess() {
        login(Role.ADMINISTRADOR);
        var item = service.getAuctionItem("iwluq47");
        assertTrue(item.name().contains("Gigantes"));
        var stats = jdbc.queryForMap("SELECT level,subtype,attack_min,attack_max,special_effects::text AS effects FROM item_weapon WHERE item_id=?", item.id());
        assertEquals(47, stats.get("level"));
        assertEquals("Launcher", stats.get("subtype"));
        assertEquals(1788, stats.get("attack_min"));
        assertEquals(3805, stats.get("attack_max"));
        assertTrue(stats.get("effects").toString().contains("13.0000%"));
        assertEquals("WEAPON", jdbc.queryForObject("SELECT category FROM game_lua_item WHERE game_code='iwluq47'", String.class));
        login(Role.MEMBRO);
        assertThrows(AppException.class, () -> service.getAuctionItem("iwluq47"));
    }

    @Test void rerunPreservesIdsManualEditsCaseInsensitiveCodesAndDeletedItems() {
        login(Role.ADMINISTRADOR);
        var id = service.getAuctionItem("iwluq47").id();
        jdbc.update("UPDATE item SET name='Manual name',game_code='IWLUQ47' WHERE id=?", id);
        jdbc.update("UPDATE item_weapon SET attack_min=9999 WHERE item_id=?", id);
        jdbc.update("UPDATE game_lua_item SET name='Manual catalog',game_code='IWLUQ47' WHERE game_code='iwluq47'");
        jdbc.update("UPDATE item SET deleted=true WHERE game_code='iwluq46'");
        entities.clear();
        var items = count("item");
        var catalog = count("game_lua_item");
        applyAgain();
        applyAgain();
        assertEquals(items, count("item"));
        assertEquals(catalog, count("game_lua_item"));
        assertEquals(id, service.getAuctionItem("iwluq47").id());
        assertEquals("Manual name", service.getAuctionItem("iwluq47").name());
        assertEquals(9999, jdbc.queryForObject("SELECT attack_min FROM item_weapon WHERE item_id=?", Integer.class, id));
        assertEquals("Manual catalog", jdbc.queryForObject("SELECT name FROM game_lua_item WHERE game_code='IWLUQ47'", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM item WHERE lower(game_code)='iwluq46' AND NOT deleted", Integer.class));
    }

    @Test void fillsMissingInventoryFromAlreadyPresentReferenceWithoutTouchingOthers() {
        jdbc.update("DELETE FROM item WHERE game_code='iwluq47'");
        var catalog = count("game_lua_item");
        applyAgain();
        login(Role.ADMINISTRADOR);
        assertNotNull(service.getAuctionItem("iwluq47"));
        assertEquals(catalog, count("game_lua_item"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM item WHERE lower(game_code)='iwluq47'", Integer.class));
    }

    @Test void allSnapshotCodesHaveReferenceAndInventoryTypeDetails() throws Exception {
        String sql;
        try (var stream = new ClassPathResource("db/migration/V147__auction_edf_variants.sql").getInputStream()) {
            sql = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var snapshot = sql.split(java.util.regex.Pattern.quote("$edf$"))[1];
        assertEquals(6200, new com.fasterxml.jackson.databind.ObjectMapper().readTree(snapshot).size());
        assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM jsonb_to_recordset(?::jsonb) s(code text)
            LEFT JOIN game_lua_item g ON lower(g.game_code)=s.code
            LEFT JOIN item i ON lower(i.game_code)=s.code AND NOT i.deleted
            LEFT JOIN item_weapon w ON w.item_id=i.id
            LEFT JOIN item_armor a ON a.item_id=i.id
            LEFT JOIN item_accessory c ON c.item_id=i.id
            LEFT JOIN item_misc m ON m.item_id=i.id
            WHERE g.id IS NULL OR i.id IS NULL OR CASE i.type
              WHEN 'WEAPON' THEN w.item_id IS NULL WHEN 'ARMOR' THEN a.item_id IS NULL
              WHEN 'ACCESSORY' THEN c.item_id IS NULL ELSE m.item_id IS NULL END
            """, Integer.class, snapshot));
    }
}
