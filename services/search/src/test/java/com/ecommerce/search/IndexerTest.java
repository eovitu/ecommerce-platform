package com.ecommerce.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.elasticsearch.ElasticsearchContainer;

class IndexerTest extends SearchTest {

    @Autowired
    ElasticsearchContainer container;

    @Test
    void eachSourceChangesOnlyItsPartAndOldVersionsAreIgnored() {
        UUID id = UUID.randomUUID();
        // Estoque e venda chegam antes do produto.
        products.saveAvailability(id, 5, true);
        products.addSold(id, 3);
        drain();
        assertThat(fetch("/api/v1/search").get("total").intValue()).isZero();

        products.saveProduct(id, 2, data("Luminária", "Luz quente", "80.00", "ACTIVE", DESK));
        products.saveProduct(id, 1, data("Nome antigo", "Luz quente", "10.00", "ACTIVE", DESK));
        products.saveAvailability(id, 4, false);
        drain();

        var item = fetch("/api/v1/search").at("/items/0");
        assertThat(item.get("name").asString()).isEqualTo("Luminária");
        assertThat(item.get("price").asString()).isEqualTo("80.00");
        assertThat(item.get("available").asBoolean()).isTrue();
        assertThat(products.totals().pending()).isZero();
    }

    @Test
    void anArchivedProductLeavesTheIndex() {
        UUID id = product("Tapete", "Antiderrapante", "70.00");
        drain();
        products.saveProduct(id, 1, data("Tapete", "Antiderrapante", "70.00", "ARCHIVED"));
        drain();
        assertThat(names("tapete")).isEmpty();
        // Arquivado sem nunca ter entrado no índice também não pode travar o worker.
        products.saveProduct(UUID.randomUUID(), 1, data("Outro", "Antiderrapante", "70.00", "ARCHIVED"));
        drain();
        assertThat(products.totals().pending()).isZero();
    }

    @Test
    void aFullReindexKeepsAnsweringAndIncludesWhatChangedMeanwhile() {
        for (int i = 0; i < 1200; i++) {
            product("Caderno " + i, "Capa dura", "15.00", DESK);
        }
        drain();
        String before = index.live().orElseThrow();
        // Um documento sobrando no índice velho não passa para o novo.
        elastic.call("PUT", "/" + before + "/_doc/" + UUID.randomUUID(), "{\"name\":\"fantasma\"}");
        assertThat(reindex.start()).isTrue();
        assertThat(reindex.start()).isFalse();

        assertThat(indexer.step()).isTrue();
        UUID copied = reindex.running().orElseThrow().lastId();
        products.saveProduct(copied, 1, data("Caderno alterado", "Capa dura", "15.00", "ACTIVE", DESK));
        UUID late = UUID.fromString("00000000-0000-4000-8000-000000000001");
        products.saveProduct(late, 0, data("Caderno atrasado", "Capa dura", "15.00", "ACTIVE", DESK));
        assertThat(index.live()).contains(before);
        assertThat(fetch("/api/v1/search?q=caderno").get("total").intValue()).isGreaterThanOrEqualTo(1200);
        drain();

        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("DONE");
        assertThat(index.live().orElseThrow()).isNotEqualTo(before);
        assertThat(index.exists(before)).isFalse();
        assertThat(fetch("/api/v1/search?q=caderno").get("total").intValue()).isEqualTo(1201);
        assertThat(names("alterado")).containsExactly("Caderno alterado");
        assertThat(names("atrasado")).containsExactly("Caderno atrasado");
        assertThat(names("fantasma")).isEmpty();
    }

    @Test
    void rebuildsAnIndexThatDisappeared() {
        product("Garrafa térmica", "Inox", "90.00");
        drain();
        index.delete(index.live().orElseThrow());
        product("Garrafa de vidro", "Com tampa", "40.00");

        drain();

        assertThat(names("garrafa")).hasSize(2);
        assertThat(reindex.latest().orElseThrow().copied()).isEqualTo(2);
    }

    @Test
    void aCopyWhoseIndexDisappearedFailsAndTheOldOneStays() {
        for (int i = 0; i < 600; i++) {
            product("Copo " + i, "Vidro", "9.00");
        }
        drain();
        String live = index.live().orElseThrow();
        reindex.start();
        indexer.step();
        index.delete(reindex.running().orElseThrow().index());
        drain();
        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("FAILED");
        assertThat(index.live()).contains(live);
    }

    @Test
    void aDocumentTheIndexRefusesDoesNotStopTheOthers() {
        UUID broken = UUID.randomUUID();
        var data = (tools.jackson.databind.node.ObjectNode) data("Quebrado", "Data impossível", "1.00", "ACTIVE");
        products.saveProduct(broken, 0, data.put("createdAt", "ontem"));
        product("Inteiro", "Tudo certo", "1.00");
        drain();

        assertThat(names("inteiro")).hasSize(1);
        assertThat(products.totals().rejected()).isOne();
        assertThat(products.totals().pending()).isZero();
        reindex.start();
        drain();
        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("DONE");
    }

    @Test
    void aReindexHealsWhatTheOldIndexRefused() {
        UUID id = product("Régua", "De metal", "5.00");
        drain();
        db.sql("UPDATE product SET index_error = 'recusado pelo mapeamento antigo' WHERE id = :id").param("id", id)
                .update();
        reindex.start();
        drain();
        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("DONE");
        assertThat(products.totals().rejected()).isZero();
    }

    /** Nome com maiúscula é recusado, como seria um mapeamento com defeito. */
    @Test
    void aReindexThatCannotStartFailsAndChangesKeepFlowing() {
        product("Pasta", "Com elástico", "12.00");
        db.sql("INSERT INTO reindex (index_name) VALUES ('products-INVALIDO')").update();
        drain();
        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("FAILED");
        assertThat(names("pasta")).hasSize(1);
        assertThat(reindex.start()).isTrue();
        drain();
        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("DONE");
    }

    @Test
    void aProductArchivedDuringTheCopyStaysOut() {
        for (int i = 0; i < 600; i++) {
            product("Clipe " + i, "Aço", "1.00");
        }
        drain();
        reindex.start();
        indexer.step();
        UUID copied = reindex.running().orElseThrow().lastId();
        products.saveProduct(copied, 1, data("Clipe", "Aço", "1.00", "ARCHIVED"));
        drain();
        assertThat(reindex.latest().orElseThrow().status()).isEqualTo("DONE");
        assertThat(fetch("/api/v1/search?q=clipe").get("total").intValue()).isEqualTo(599);
    }

    /** Pausado, o Elasticsearch aceita a conexão e não responde. */
    @Test
    void withElasticsearchHangingChangesWaitAndTheSearchSaysSo() throws Exception {
        UUID id = product("Agenda", "Doze meses", "25.00");
        drain();
        var docker = container.getDockerClient();
        docker.pauseContainerCmd(container.getContainerId()).exec();
        try {
            products.saveProduct(id, 1, data("Agenda", "Doze meses", "20.00", "ACTIVE"));
            assertThatThrownBy(indexer::step).isInstanceOf(Elastic.UnavailableException.class);
            assertThat(products.totals().pending()).isOne();
            long began = System.nanoTime();
            http.perform(get("/api/v1/search")).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("SEARCH_UNAVAILABLE"));
            assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofSeconds(5));
        } finally {
            docker.unpauseContainerCmd(container.getContainerId()).exec();
        }
        drain();
        assertThat(fetch("/api/v1/search?q=agenda").at("/items/0/price").asString()).isEqualTo("20.00");
    }

    @Test
    void anIndexFromAnotherDatabaseDoesNotHideNewChanges() {
        UUID id = product("Relógio", "De parede", "60.00");
        drain();
        db.sql("TRUNCATE product").update();
        products.saveProduct(id, 0, data("Relógio", "De parede", "50.00", "ACTIVE"));
        drain();
        assertThat(fetch("/api/v1/search?q=relogio").at("/items/0/price").asString()).isEqualTo("50.00");
    }
}
