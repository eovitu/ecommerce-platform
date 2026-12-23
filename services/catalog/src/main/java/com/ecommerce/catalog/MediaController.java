package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MediaController {

    private final MediaStore media;

    MediaController(MediaStore media) {
        this.media = media;
    }

    @GetMapping(MediaStore.URL_PREFIX + "{file}")
    ResponseEntity<Resource> image(@PathVariable String file) {
        Resource resource = media.find(file).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "MEDIA_NOT_FOUND", "Imagem não encontrada", "Imagem não encontrada."));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.endsWith(".webp") ? "image/webp" : "image/jpeg"))
                // O nome muda quando o conteúdo muda.
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=31536000, immutable")
                .header("X-Content-Type-Options", "nosniff")
                .body(resource);
    }
}
