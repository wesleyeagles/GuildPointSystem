package com.guild.app.inventory.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryParseTest {

    @Test
    void readsOneStackPerLine() {
        var out = InventoryService.parse("0\t0\t99\tabc0f\tHP Potion 1000\n4\t19\t1\t\tLeon's Weapon Parts Box\n");
        assertThat(out).contains(List.of(
            new InventoryService.Stack(0, 0, "HP Potion 1000", "abc0f", 99),
            new InventoryService.Stack(4, 19, "Leon's Weapon Parts Box", null, 1)));
    }

    @Test
    void emptyBodyIsEmptyBags() {
        assertThat(InventoryService.parse("")).contains(List.of());
        assertThat(InventoryService.parse(null)).contains(List.of());
    }

    @Test
    void rejectsTheWholeCopyOnAnyBadLine() {
        assertThat(InventoryService.parse("0\t0\t1\t\tA\n5\t0\t1\t\tB")).isEmpty();        // bolsa 5
        assertThat(InventoryService.parse("0\t20\t1\t\tA")).isEmpty();                    // slot 20
        assertThat(InventoryService.parse("0\t0\t0\t\tA")).isEmpty();                     // quantidade 0
        assertThat(InventoryService.parse("0\t0\t1\tXYZ\tA")).isEmpty();                  // código fora do formato
        assertThat(InventoryService.parse("0\t0\t1\t\t")).isEmpty();                      // sem nome
        assertThat(InventoryService.parse("0\t0\t1\t\tA\n0\t0\t2\t\tB")).isEmpty();       // slot repetido
        assertThat(InventoryService.parse("0\t0\t1\tA")).isEmpty();                       // campo faltando
    }
}
