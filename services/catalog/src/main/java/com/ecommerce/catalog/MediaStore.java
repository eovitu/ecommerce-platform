package com.ecommerce.catalog;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Imagens enviadas ficam no volume; as de exemplo vêm dentro do serviço. */
@Component
class MediaStore {

    static final String URL_PREFIX = "/api/v1/media/";
    private static final Pattern NAME = Pattern.compile("[a-z0-9-]+-(400|800|1600)\\.(jpg|webp)");

    private final Path directory;
    private final ImageProcessor processor;

    MediaStore(@Value("${catalog.media-dir:/media}") Path directory, ImageProcessor processor) {
        this.directory = directory;
        this.processor = processor;
    }

    /** Grava as três larguras e devolve a URL da de 800. O nome sai só do conteúdo. */
    String save(byte[] original) {
        Map<Integer, byte[]> files = processor.resize(original);
        String hash = sha256(original);
        try {
            Files.createDirectories(directory);
            for (var file : files.entrySet()) {
                write(directory.resolve(hash + "-" + file.getKey() + ".jpg"), file.getValue());
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return URL_PREFIX + hash + "-800.jpg";
    }

    Optional<Resource> find(String name) {
        if (!NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        Path file = directory.resolve(name);
        if (Files.isRegularFile(file)) {
            return Optional.of(new FileSystemResource(file));
        }
        return Optional.<Resource>of(new ClassPathResource("media/" + name)).filter(Resource::exists);
    }

    /** Temporário e depois move, para ninguém ler um arquivo pela metade. */
    private void write(Path target, byte[] content) throws IOException {
        // O mesmo nome é sempre o mesmo conteúdo.
        if (Files.exists(target)) {
            return;
        }
        Path temporary = Files.createTempFile(directory, "upload-", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, target, ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
