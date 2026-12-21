package com.guild.app.shout.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GameTextTest {

    private final GameText text = GameText.load();

    @Test
    void translatesExactTextsAndKeepsUnknownOnes() {
        assertThat(text.translate("Senha inválida")).isEqualTo("Wrong password");
        assertThat(text.translate("  Check encerrado. ")).isEqualTo("Check closed.");
        assertThat(text.translate("Texto que ninguém traduziu")).isEqualTo("Texto que ninguém traduziu");
        assertThat(text.translate(null)).isNull();
    }

    @Test
    void fillsTemplatesWithTheValues() {
        assertThat(text.translate("Lance recusado: o lance mínimo é 120 (lance atual 110 + 10), ou all-in com todo o seu saldo (95 pts)."))
            .isEqualTo("Bid refused: the minimum bid is 120 (current bid 110 + 10), or all-in with your whole balance (95 pts).");
        assertThat(text.translate("Wesley deu um lance de 300 pts")).isEqualTo("Wesley bid 300 pts");
        assertThat(text.translate("Leilão encerrado! Vencedor: Wesley com 300 pts.")).isEqualTo("Auction closed! Winner: Wesley with 300 pts.");
        assertThat(text.translate("Ana entrou no grupo")).isEqualTo("Ana joined the group");
    }

    @Test
    void translatesKnownValuesInsideTemplates() {
        assertThat(text.translate("Wesley adicionou 5 minutos ao leilão.")).isEqualTo("Wesley added 5 minutes to the auction.");
        assertThat(text.translate("Wesley adicionou 1 hora ao leilão.")).isEqualTo("Wesley added 1 hour to the auction.");
        assertThat(text.translate("Lance recusado: o lance atual já é 50 (sem líder), maior que o seu 40."))
            .isEqualTo("Bid refused: the current bid is already 50 (no leader), higher than your 40.");
    }

    @Test
    void rejectsMalformedLines() {
        assertThatThrownBy(() -> GameText.parse(List.of("sem separador")))
            .isInstanceOf(IllegalStateException.class);
        assertThat(GameText.parse(List.of("# comentário", "", "Oi >> Hi")).size()).isEqualTo(1);
    }
}
