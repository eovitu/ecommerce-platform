package com.ecommerce.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class MediaApiTest extends ApiTest {

    private static final String MEDIA = "/api/v1/media/";

    @Test
    void servesBundledImagesPubliclyAndForever() throws Exception {
        http.perform(get(MEDIA + "amostra-800.webp")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/webp"))
                .andExpect(header().string("Cache-Control", "public, max-age=31536000, immutable"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes("classpath-webp".getBytes()));
        http.perform(get(MEDIA + "amostra-400.jpg")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"));
    }

    @Test
    void mediaDirectoryComesBeforeTheClasspath() throws Exception {
        Path directory = Files.createDirectories(Path.of("target/test-media"));
        Path file = Files.writeString(directory.resolve("amostra-400.jpg"), "volume");
        try {
            http.perform(get(MEDIA + "amostra-400.jpg")).andExpect(status().isOk())
                    .andExpect(content().bytes("volume".getBytes()));
        } finally {
            Files.delete(file);
        }
    }

    @Test
    void anythingElseIsNotFound() throws Exception {
        for (String name : List.of("nao-existe-800.jpg", "amostra-500.webp", "amostra-800.png", "Amostra-800.webp",
                "amostra.webp", "application.yml", "amostra-800.webp.tmp", "a/amostra-800.webp",
                "a".repeat(400) + "-800.jpg")) {
            http.perform(get(MEDIA + name)).andExpect(status().isNotFound())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                    .andExpect(jsonPath("$.status").value(404));
        }
    }
}
