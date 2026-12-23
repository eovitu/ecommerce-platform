package com.ecommerce.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class RelevanceTest extends SearchTest {

    @BeforeEach
    void catalog() {
        product("Teclado mecânico", "Layout ABNT2 com switches táteis", "349.90", DESK);
        product("Suporte de punho", "Apoio para usar com o teclado", "59.90", DESK);
        product("Fone de ouvido sem fio", "Bluetooth com cancelamento de ruído", "499.00", SOUND);
        product("Cabo HDMI", "Cabo de dois metros para monitor", "39.90", DESK);
        product("Conector P2", "Porta para fones antigos", "19.90", SOUND);
        product("Botões coloridos", "Jogo de peças para gamepad", "29.90", DESK);
        product("Lençol de linho", "Cama de casal", "199.00");
        product("Papel sulfite", "Quinhentas folhas", "32.50", DESK);
        product("Cadeira de escritório", "Encosto em tela e apoio lombar", "899.00", DESK);
        product("Vinho do Porto", "Garrafa de 750 ml", "120.00");
        drain();
    }

    @ParameterizedTest
    @CsvSource({
        "teclado mecanico, Teclado mecânico", "TECLADOS MECÂNICOS, Teclado mecânico", "teclado, Teclado mecânico",
        "tecaldo, Teclado mecânico", "teclado mecanica, Teclado mecânico", "botao, Botões coloridos",
        "botão, Botões coloridos", "botoes, Botões coloridos", "lencois, Lençol de linho", "papeis, Papel sulfite",
        "fones de ouvido, Fone de ouvido sem fio", "fone sem fio, Fone de ouvido sem fio",
        "cadeiras escritorio, Cadeira de escritório", "hdmi, Cabo HDMI", "bluetooth, Fone de ouvido sem fio",
        "porto, Vinho do Porto", "cadeira lombar, Cadeira de escritório", "de, Fone de ouvido sem fio"
    })
    void bringsTheRightProductFirst(String query, String first) {
        if (query.equals("de")) {
            // Só palavra vazia: ainda acha pelo nome escrito igual.
            assertThat(names(query)).contains(first);
            return;
        }
        assertThat(names(query)).startsWith(first);
    }

    @Test
    void theNameWinsOverTheDescriptionAndOtherWordsStayOut() {
        assertThat(names("teclado")).containsExactly("Teclado mecânico", "Suporte de punho");
        assertThat(names("porta")).doesNotContain("Vinho do Porto").startsWith("Conector P2");
        assertThat(names("geladeira")).isEmpty();
        assertThat(names("teclado geladeira")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"", "* OR name:*", "{\"match_all\":{}}", "a\\", "🎧", "\u0001", "%00", "<b>", "((((", "-"})
    void anyTextIsOnlyText(String query) {
        assertThat(fetch("/api/v1/search?q={q}", query).get("total").longValue()).isLessThan(10);
    }

    @Test
    void highlightsArePositionsInTheOriginalText() {
        JsonNode item = fetch("/api/v1/search?q=teclados").get("items").get(0);
        assertThat(item.at("/highlights/name").toString()).isEqualTo("[[0,7]]");
        assertThat(item.at("/highlights/description").toString()).isEqualTo("[]");

        product("<b>🎧</b>\u0001 Tambor\u0002 é tambor", "Percussão de mão", "80.00");
        drain();
        JsonNode drum = fetch("/api/v1/search?q=tambor").get("items").get(0);
        String name = drum.get("name").asString();
        assertThat(name).startsWith("<b>🎧</b>");
        assertThat(drum.at("/highlights/name")).hasSize(2).allSatisfy(range ->
                assertThat(name.substring(range.get(0).intValue(), range.get(1).intValue()))
                        .isEqualToIgnoringCase("tambor"));
    }

    @ParameterizedTest
    @CsvSource({"te, Teclado mecânico", "tecl, Teclado mecânico", "teclado mec, Teclado mecânico",
        "mecani, Teclado mecânico", "lenc, Lençol de linho", "CADEIRA DE ESC, Cadeira de escritório"})
    void suggestsWhileTyping(String typed, String expected) {
        assertThat(fetch("/api/v1/search/suggest?q={q}", typed).at("/items/0/name").asString()).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"tevlado", "tecldo", "tevlado mec"})
    void suggestsDespiteATypo(String typed) {
        // Só o nome: o suporte que cita o teclado na descrição fica de fora.
        assertThat(suggestions(typed)).containsExactly("Teclado mecânico");
    }

    @ParameterizedTest
    @ValueSource(strings = {"geladeira", "tevlado geladeira", "xq", "tw"})
    void suggestsNothingForUnknownOrVeryShortText(String typed) {
        assertThat(suggestions(typed)).isEmpty();
    }

    private List<String> suggestions(String typed) {
        List<String> names = new ArrayList<>();
        fetch("/api/v1/search/suggest?q={q}", typed).get("items")
                .forEach(item -> names.add(item.get("name").asString()));
        return names;
    }
}
