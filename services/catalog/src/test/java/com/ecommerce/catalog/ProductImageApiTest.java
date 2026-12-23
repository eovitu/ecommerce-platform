package com.ecommerce.catalog;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.EventContract;
import com.ecommerce.platform.test.TestTokens;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

class ProductImageApiTest extends ApiTest {

    private static final Path MEDIA = Path.of("target/test-media");

    private String product;

    @BeforeEach
    void emptyMediaAndOneProduct() throws Exception {
        Files.createDirectories(MEDIA);
        for (Path file : mediaFiles()) {
            Files.delete(file);
        }
        product = product("Teclado", category("Mesa"));
        jdbc.sql("DELETE FROM outbox_event").update();
    }

    @Test
    void uploadStoresThreeWidthsAndAddsTheImage() throws Exception {
        byte[] original = TestImages.jpeg(2000, 1000);

        JsonNode body = read(upload(product, original, "  Teclado visto de cima  ").andExpect(status().isCreated()));

        String hash = sha256(original);
        assertThat(body.get("version").asLong()).isEqualTo(1);
        assertThat(body.get("images").get(0).get("url").asString()).isEqualTo("/api/v1/media/" + hash + "-800.jpg");
        assertThat(body.get("images").get(0).get("alt").asString()).isEqualTo("Teclado visto de cima");
        assertThat(mediaFiles()).extracting(file -> file.getFileName().toString())
                .containsExactlyInAnyOrder(hash + "-400.jpg", hash + "-800.jpg", hash + "-1600.jpg");
        for (int width : new int[] {400, 800, 1600}) {
            BufferedImage stored = stored(hash, width);
            assertThat(stored.getWidth()).isEqualTo(width);
            assertThat(stored.getHeight()).isEqualTo(width / 2);
        }
        String payload = jdbc.sql("SELECT payload::text FROM outbox_event WHERE type = 'product.upserted'")
                .query(String.class).single();
        EventContract.verify("product.upserted", payload);
        JsonNode event = json.readTree(payload);
        assertThat(event.get("aggregateVersion").asLong()).isEqualTo(1);
        assertThat(event.get("data").get("images").get(0).get("url").asString()).endsWith(hash + "-800.jpg");
    }

    @Test
    void smallImageIsNeverEnlarged() throws Exception {
        byte[] original = TestImages.encode(TestImages.solid(300, 200, Color.BLUE), "png");

        upload(product, original, "Pequena").andExpect(status().isCreated());

        for (int width : new int[] {400, 800, 1600}) {
            assertThat(stored(sha256(original), width).getWidth()).isEqualTo(300);
        }
    }

    @Test
    void hugeImageStillProducesTheLargestWidth() throws Exception {
        byte[] original = TestImages.jpeg(5000, 3000);

        upload(product, original, "Grande").andExpect(status().isCreated());

        BufferedImage stored = stored(sha256(original), 1600);
        assertThat(stored.getWidth()).isEqualTo(1600);
        assertThat(stored.getHeight()).isEqualTo(960);
    }

    @Test
    void transparentPngGoesOverTheStoreBackground() throws Exception {
        byte[] original = TestImages.encode(new BufferedImage(500, 500, BufferedImage.TYPE_INT_ARGB), "png");

        upload(product, original, "Transparente").andExpect(status().isCreated());

        assertColor(stored(sha256(original), 400).getRGB(10, 10), new Color(0xE6E7E4));
    }

    @Test
    void grayImageKeepsItsTone() throws Exception {
        BufferedImage gray = new BufferedImage(100, 100, BufferedImage.TYPE_BYTE_GRAY);
        WritableRaster raster = gray.getRaster();
        for (int x = 0; x < 100; x++) {
            for (int y = 0; y < 100; y++) {
                raster.setSample(x, y, 0, 128);
            }
        }
        byte[] original = TestImages.encode(gray, "png");

        upload(product, original, "Cinza").andExpect(status().isCreated());

        assertColor(stored(sha256(original), 400).getRGB(50, 50), new Color(128, 128, 128));
    }

    @Test
    void exifOrientationIsAppliedAndMetadataRemoved() throws Exception {
        BufferedImage halves = TestImages.solid(600, 200, Color.RED);
        var graphics = halves.createGraphics();
        graphics.setColor(Color.BLUE);
        graphics.fillRect(300, 0, 300, 200);
        graphics.dispose();
        byte[] original = TestImages.withOrientation(TestImages.encode(halves, "jpg"), 6);

        upload(product, original, "Em pé").andExpect(status().isCreated());

        BufferedImage stored = stored(sha256(original), 800);
        assertThat(stored.getWidth()).isEqualTo(200);
        assertThat(stored.getHeight()).isEqualTo(600);
        // Girada 90 graus no sentido horário: o lado esquerdo vai para cima.
        assertColor(stored.getRGB(100, 100), Color.RED);
        assertColor(stored.getRGB(100, 500), Color.BLUE);
        String bytes = new String(Files.readAllBytes(MEDIA.resolve(sha256(original) + "-800.jpg")), ISO_8859_1);
        assertThat(bytes).doesNotContain("Exif");
    }

    @Test
    void anythingButAWholeJpegOrPngIsInvalid() throws Exception {
        byte[] jpeg = TestImages.jpeg(400, 400);
        byte[] png = TestImages.encode(TestImages.solid(400, 400, Color.RED), "png");
        List<byte[]> invalid = List.of(new byte[0], "não é imagem".getBytes(),
                TestImages.encode(TestImages.solid(10, 10, Color.RED), "gif"),
                Arrays.copyOf(jpeg, jpeg.length / 2), Arrays.copyOf(png, png.length / 2),
                new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3});

        for (byte[] bytes : invalid) {
            upload(product, bytes, "Ruim").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("IMAGE_INVALID"));
        }
        assertUnchanged();
    }

    @Test
    void moreThanFortyMegapixelsIsRefusedFromTheHeader() throws Exception {
        upload(product, TestImages.pngHeaderOnly(8000, 5001), "Enorme").andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
        assertUnchanged();
    }

    @Test
    void moreThanFiveMegabytesIsRefused() throws Exception {
        upload(product, new byte[5 * 1024 * 1024 + 1], "Pesada").andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
        assertUnchanged();
    }

    @Test
    void altTextIsRequired() throws Exception {
        for (String alt : List.of("   ", "a".repeat(201), "a\0b")) {
            upload(product, TestImages.jpeg(10, 10), alt).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.errors[0].field").value("alt"));
        }
        assertUnchanged();
    }

    @Test
    void unknownProductIsNotFoundAndNothingIsWritten() throws Exception {
        upload(UUID.randomUUID().toString(), TestImages.jpeg(10, 10), "Foto").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        assertThat(mediaFiles()).isEmpty();
    }

    @Test
    void aProductHoldsAtMostEightImages() throws Exception {
        for (int i = 1; i <= 8; i++) {
            upload(product, TestImages.jpeg(i * 10, 10), "Foto " + i).andExpect(status().isCreated());
        }

        upload(product, TestImages.jpeg(90, 10), "Nona").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IMAGE_LIMIT"));

        JsonNode current = fetch(ADMIN_PRODUCTS + "/" + product);
        assertThat(current.get("version").asLong()).isEqualTo(8);
        assertThat(current.get("images")).hasSize(8);
        assertThat(current.get("images").get(7).get("alt").asString()).isEqualTo("Foto 8");
    }

    @Test
    void putKeepsReordersAndRemovesUploadedImages() throws Exception {
        upload(product, TestImages.jpeg(10, 10), "Um").andExpect(status().isCreated());
        JsonNode current = read(upload(product, TestImages.jpeg(20, 10), "Dois").andExpect(status().isCreated()));
        String first = current.get("images").get(0).get("url").asString();
        String second = current.get("images").get(1).get("url").asString();

        Map<String, Object> body = productBody("Teclado", current.get("categories").get(0).get("id").asString());
        body.put("version", 2);
        body.put("images", List.of(Map.of("url", second, "alt", "Dois"), Map.of("url", first, "alt", "Um")));
        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + product), body))).andExpect(status().isOk())
                .andExpect(jsonPath("$.images[0].url").value(second))
                .andExpect(jsonPath("$.images[1].url").value(first));

        body.put("version", 3);
        body.put("images", Stream.generate(() -> Map.of("url", first, "alt", "Um")).limit(8).toList());
        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + product), body))).andExpect(status().isOk());
        body.put("version", 4);
        body.put("images", Stream.generate(() -> Map.of("url", first, "alt", "Um")).limit(9).toList());
        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + product), body)))
                .andExpect(status().isUnprocessableContent());
    }

    private ResultActions upload(String id, byte[] bytes, String alt) throws Exception {
        return http.perform(multipart(ADMIN_PRODUCTS + "/" + id + "/images")
                .file(new MockMultipartFile("file", "../../foto.jpg", "image/jpeg", bytes))
                .param("alt", alt)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.admin(UUID.randomUUID())));
    }

    private void assertUnchanged() throws Exception {
        assertThat(mediaFiles()).isEmpty();
        assertThat(fetch(ADMIN_PRODUCTS + "/" + product).get("version").asLong()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM outbox_event").query(Integer.class).single()).isZero();
    }

    private static List<Path> mediaFiles() throws IOException {
        try (Stream<Path> files = Files.list(MEDIA)) {
            return files.toList();
        }
    }

    private static BufferedImage stored(String hash, int width) throws IOException {
        return TestImages.decode(Files.readAllBytes(MEDIA.resolve(hash + "-" + width + ".jpg")));
    }

    private static void assertColor(int rgb, Color expected) {
        Color actual = new Color(rgb);
        assertThat(actual.getRed()).isBetween(expected.getRed() - 4, expected.getRed() + 4);
        assertThat(actual.getGreen()).isBetween(expected.getGreen() - 4, expected.getGreen() + 4);
        assertThat(actual.getBlue()).isBetween(expected.getBlue() - 4, expected.getBlue() + 4);
    }

    private static String sha256(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
