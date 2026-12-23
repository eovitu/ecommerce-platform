package com.ecommerce.platform.test;

import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class EventContract {

    private EventContract() {
    }

    /** Confere o que foi gravado no outbox com o JSON Schema de contracts/events. */
    public static void verify(String eventType, String payload) throws IOException {
        var problems = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(read(eventType + ".schema.json"))
                .validate(payload, InputFormat.JSON);
        if (!problems.isEmpty()) {
            throw new AssertionError(eventType + " fora do contrato: " + problems + "\n" + payload);
        }
    }

    public static String example(String eventType) throws IOException {
        return read("examples/" + eventType + ".json");
    }

    private static String read(String file) throws IOException {
        return Files.readString(Path.of(System.getProperty("contracts.dir"), "events").resolve(file));
    }
}
