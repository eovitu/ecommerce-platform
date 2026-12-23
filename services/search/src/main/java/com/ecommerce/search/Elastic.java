package com.ecommerce.search;

import co.elastic.clients.transport.rest5_client.low_level.Request;
import co.elastic.clients.transport.rest5_client.low_level.Response;
import co.elastic.clients.transport.rest5_client.low_level.ResponseException;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** As consultas são o JSON da documentação da Elastic; o cliente oficial cuida só das conexões. */
@Component
class Elastic {

    /** Fora do ar, sobrecarregado ou ainda sem índice: vale tentar de novo. */
    static class UnavailableException extends RuntimeException {
        UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final ContentType NDJSON = ContentType.create("application/x-ndjson", "UTF-8");

    private final Rest5Client client;
    private final JsonMapper json;

    Elastic(Rest5Client client, JsonMapper json) {
        this.client = client;
        this.json = json;
    }

    /** Vazio quando a resposta é 404. */
    Optional<JsonNode> find(String method, String path, Object body) {
        Request request = new Request(method, path);
        if (body != null) {
            request.setJsonEntity(body instanceof String text ? text : json.writeValueAsString(body));
        }
        return send(request);
    }

    JsonNode call(String method, String path, Object body) {
        return find(method, path, body)
                .orElseThrow(() -> new UnavailableException(method + " " + path + ": 404", null));
    }

    JsonNode bulk(String lines) {
        Request request = new Request("POST", "/_bulk");
        request.setEntity(new StringEntity(lines, NDJSON));
        return send(request).orElseThrow(() -> new UnavailableException("bulk: 404", null));
    }

    private Optional<JsonNode> send(Request request) {
        String name = request.getMethod() + " " + request.getEndpoint();
        try {
            Response response = perform(request);
            int status = response.getStatusCode();
            if (status == 404) {
                return Optional.empty();
            }
            JsonNode body = response.getEntity() == null ? json.createObjectNode() : read(response);
            if (status == 400) {
                throw new IllegalStateException(name + " refused: " + body.at("/error/type").asString() + ", "
                        + body.at("/error/reason").asString());
            }
            if (status >= 300) {
                throw new UnavailableException(name + ": " + status, null);
            }
            return Optional.of(body);
        } catch (IOException | JacksonException away) {
            throw new UnavailableException(name + ": " + away, away);
        }
    }

    /** O cliente só lança a partir de 500: um 400 ou 429 volta como resposta comum. */
    private Response perform(Request request) throws IOException {
        try {
            return client.performRequest(request);
        } catch (ResponseException refused) {
            return refused.getResponse();
        }
    }

    private JsonNode read(Response response) throws IOException {
        try (InputStream body = response.getEntity().getContent()) {
            return json.readTree(body);
        }
    }
}
