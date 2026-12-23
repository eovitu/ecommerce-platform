package com.ecommerce.platform.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

public final class OpenApiContract {

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    private OpenApiContract() {
    }

    /** Compara o OpenAPI do serviço com contracts/openapi. Use -Dcontracts.update=true para regravar. */
    public static void verify(String serviceName, String actualJson) throws IOException {
        Path file = Path.of(System.getProperty("contracts.dir"), "openapi", serviceName + ".json");
        JsonNode actual = sorted(JSON.readTree(actualJson));
        // O endereço muda a cada execução por causa da porta aleatória.
        ((ObjectNode) actual).remove("servers");
        if (Boolean.getBoolean("contracts.update")) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, JSON.writeValueAsString(actual).replace("\r\n", "\n") + "\n");
            return;
        }
        if (!Files.exists(file) || !JSON.readTree(Files.readString(file)).equals(actual)) {
            throw new AssertionError("OpenAPI de " + serviceName + " mudou. Se foi de propósito, rode "
                    + "mvnw test -Dcontracts.update=true e revise o diff de " + file);
        }
    }

    private static JsonNode sorted(JsonNode node) {
        if (node.isObject()) {
            Map<String, JsonNode> fields = new TreeMap<>();
            node.properties().forEach(entry -> fields.put(entry.getKey(), sorted(entry.getValue())));
            ObjectNode result = JSON.createObjectNode();
            fields.forEach(result::set);
            return result;
        }
        if (node.isArray()) {
            var result = JSON.createArrayNode();
            node.forEach(item -> result.add(sorted(item)));
            return result;
        }
        return node;
    }
}
