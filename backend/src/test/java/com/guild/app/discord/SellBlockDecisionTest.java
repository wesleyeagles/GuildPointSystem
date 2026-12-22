package com.guild.app.discord;

import com.guild.app.common.enums.Role;
import com.guild.app.member.entity.Member;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SellBlockDecisionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);
    private static final List<String> GUILDS = List.of("BlackLisT", "BIackLisT");

    private static Member member(long id, String nick) {
        var m = new Member();
        m.setId(id);
        m.setNickname(nick);
        m.setRole(Role.MEMBRO);
        return m;
    }

    private static final Member ILSA = member(1, "ILSA");
    private static final Member SYLLA = member(2, "Sylla");
    private static final Map<String, List<Member>> SITE = Map.of("ilsa", List.of(ILSA), "sylla", List.of(SYLLA));

    private static SellBlockDecision.Result decide(SellBlockScreenshotReader.Row... rows) {
        return SellBlockDecision.decide(List.of(rows), GUILDS, TODAY,
                c -> SITE.getOrDefault(c.toLowerCase(), List.of()));
    }

    private static SellBlockScreenshotReader.Row row(String c, String g, String d) {
        return new SellBlockScreenshotReader.Row(c, g, d);
    }

    @Test
    void blocksTheMemberNamedInThePrint() {
        var r = decide(row("ILSA", "BlackLisT", "2027-01-14"));
        assertThat(r.problems()).isEmpty();
        assertThat(r.targets()).singleElement().satisfies(t -> {
            assertThat(t.member()).isSameAs(ILSA);
            assertThat(t.until()).isEqualTo(LocalDate.of(2027, 1, 14));
        });
    }

    @Test
    void lastDayIsStillValid() {
        assertThat(decide(row("ILSA", "BIackLisT", "2026-12-21")).targets()).hasSize(1);
    }

    @Test
    void rejectsExpiredOtherGuildAndNoLock() {
        assertThat(decide(row("ILSA", "BlackLisT", "2026-11-14")).problems()).singleElement()
                .asString().contains("venceu em 14/11/2026");
        assertThat(decide(row("ILSA", "EMBER", "2027-01-14")).problems()).singleElement()
                .asString().contains("EMBER");
        assertThat(decide(row("ILSA", "BlackLisT", "")).targets()).isEmpty();
    }

    @Test
    void severalRowsInOnePrint() {
        var r = decide(row("ILSA", "BlackLisT", "2027-01-14"), row("Sylla", "BlackLisT", "2026-12-24"));
        assertThat(r.targets()).extracting(SellBlockDecision.Target::member).containsExactly(ILSA, SYLLA);
    }

    @Test
    void normalizeTreatsIAndLAndSpacesAlike() {
        assertThat(SellBlockDecision.normalize("SyIla")).isEqualTo(SellBlockDecision.normalize("Sylla"));
        assertThat(SellBlockDecision.normalize("Danonao Grosso")).isEqualTo(SellBlockDecision.normalize("DanonaoGrosso"));
    }

    @Test
    void toleratesOneMisreadLetterInTheGuild() {
        // Leitura real de 22/12: "BlackLisT" saiu como "BlackListT".
        assertThat(decide(row("ILSA", "BlackListT", "2027-01-14")).targets()).hasSize(1);
        assertThat(decide(row("ILSA", "BlackLis", "2027-01-14")).targets()).hasSize(1);
        // Duas letras de diferença ou outra guild continuam recusadas.
        assertThat(decide(row("ILSA", "BlackListTT", "2027-01-14")).targets()).isEmpty();
        assertThat(decide(row("ILSA", "EMBER", "2027-01-14")).targets()).isEmpty();
    }

    @Test
    void unknownCharacter() {
        assertThat(decide(row("SkandalouZ", "BlackLisT", "2027-01-01")).problems()).singleElement()
                .asString().contains("nenhum membro");
    }
}
