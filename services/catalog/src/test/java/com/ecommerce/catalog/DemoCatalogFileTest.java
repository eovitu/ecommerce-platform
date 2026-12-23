package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Confere o arquivo de exemplo de verdade: o que a API recusaria também não pode entrar pelo seed. */
class DemoCatalogFileTest {

    @Test
    void bundledProductsAreValidAndTheirPicturesExist() throws Exception {
        List<DemoSeed.Item> items;
        try (InputStream content = new ClassPathResource("demo/products.json").getInputStream()) {
            items = JsonMapper.builder().build().readValue(content, new TypeReference<>() { });
        }

        assertThat(items).extracting(DemoSeed.Item::slug).containsExactlyInAnyOrder("fone-grafite", "mouse-sem-fio",
                "fone-salvia", "caixa-de-som-bluetooth", "teclado-areia", "fones-sem-fio-creme", "microfone-estudio",
                "teclado-edicao-limitada", "teclado-mecanico", "caixa-seixo", "luminaria-de-mesa", "fone-prata",
                "microfone-usb", "fones-sem-fio-preto", "cabo-trancado");
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (DemoSeed.Item item : items) {
                ProductWrite write = new ProductWrite(item.name(), item.description(), item.price(),
                        List.of(UUID.randomUUID()), item.images(), null);
                assertThat(factory.getValidator().validate(write)).as(item.slug()).isEmpty();
                for (Image image : item.images()) {
                    assertThat(image.url()).matches("/api/v1/media/[a-z0-9-]+-800\\.(jpg|webp)");
                    String name = image.url().substring(MediaStore.URL_PREFIX.length());
                    for (String width : List.of("-400.", "-800.", "-1600.")) {
                        assertThat(new ClassPathResource("media/" + name.replace("-800.", width)).exists())
                                .as(name + " " + width).isTrue();
                    }
                }
            }
        }
    }

    @Test
    void bundledReviewsFitTheTableAndPointToProducts() throws Exception {
        JsonMapper json = JsonMapper.builder().build();
        List<DemoSeed.Item> products;
        List<DemoSeed.DemoReview> reviews;
        try (InputStream content = new ClassPathResource("demo/products.json").getInputStream()) {
            products = json.readValue(content, new TypeReference<>() { });
        }
        try (InputStream content = new ClassPathResource("demo/reviews.json").getInputStream()) {
            reviews = json.readValue(content, new TypeReference<>() { });
        }

        assertThat(reviews).isNotEmpty();
        assertThat(products).extracting(DemoSeed.Item::slug)
                .containsAll(reviews.stream().map(DemoSeed.DemoReview::product).toList());
        assertThat(reviews).allSatisfy(review -> {
            assertThat(review.rating()).isBetween(1, 5);
            assertThat(review.author()).isNotBlank().hasSizeLessThanOrEqualTo(80);
            assertThat(review.title()).isNotBlank().hasSizeLessThanOrEqualTo(120);
            assertThat(review.body()).isNotBlank().hasSizeLessThanOrEqualTo(1000);
            assertThat(review.daysAgo()).isNotNegative();
        });
        // O id sai destes três campos: repetidos, o segundo seria ignorado em silêncio.
        assertThat(reviews).extracting(review -> review.product() + review.author() + review.title())
                .doesNotHaveDuplicates();
    }
}
