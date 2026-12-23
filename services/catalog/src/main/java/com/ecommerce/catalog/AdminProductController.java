package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.FieldProblem;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/products")
class AdminProductController {

    private final ProductService products;
    private final MediaStore media;

    AdminProductController(ProductService products, MediaStore media) {
        this.products = products;
        this.media = media;
    }

    @GetMapping
    CursorPage<ProductResponse> list(@RequestParam(required = false) ProductStatus status,
            @RequestParam(required = false) String q, @RequestParam(required = false) UUID category,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        return products.list(status, category, q, limit, cursor);
    }

    @GetMapping("/{id}")
    ProductResponse get(@PathVariable UUID id) {
        return products.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ProductResponse create(@Valid @RequestBody ProductWrite write) {
        return products.create(write);
    }

    @ApiResponse(responseCode = "409", description = "Outra pessoa editou o produto")
    @ResponseStatus(HttpStatus.OK)
    @PutMapping("/{id}")
    ProductResponse update(@PathVariable UUID id, @Valid @RequestBody ProductWrite write) {
        return products.update(id, write);
    }

    /** Os arquivos são gravados antes da transação; se ela falhar, sobra só um arquivo sem uso. */
    @ApiResponse(responseCode = "409", description = "Limite de imagens")
    @ApiResponse(responseCode = "413", description = "Imagem grande demais")
    @PostMapping(value = "/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ProductResponse addImage(@PathVariable UUID id, @RequestPart("file") MultipartFile file,
            @RequestParam String alt) throws IOException {
        String text = alt.strip();
        if (text.isEmpty() || text.length() > 200 || text.indexOf('\0') >= 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR", "Dados inválidos",
                    "Confira os campos informados.")
                    .withErrors(List.of(new FieldProblem("alt",
                            "Informe o texto alternativo, com até 200 caracteres.")));
        }
        products.requireRoomForImage(id);
        if (file.getSize() > ImageProcessor.MAX_BYTES) {
            throw ImageProcessor.tooLarge();
        }
        return products.addImage(id, new Image(media.save(file.getBytes()), text));
    }

    @PostMapping("/{id}/archive")
    ProductResponse archive(@PathVariable UUID id) {
        return products.archive(id);
    }
}
