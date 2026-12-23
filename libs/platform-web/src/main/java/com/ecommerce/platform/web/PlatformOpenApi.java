package com.ecommerce.platform.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Completa o contrato que o springdoc gera: erros em problem+json, token onde é exigido e, nas respostas,
 * o que sempre vem preenchido.
 */
final class PlatformOpenApi {

    /** O que as regras de segurança do serviço respondem. role nulo é quem não entrou. */
    interface Access {
        boolean allowed(String method, String path, String role);
    }

    private static final String BEARER = "bearerAuth";
    private static final String SCHEMAS = "#/components/schemas/";
    private static final String OPTIONAL = "x-optional";

    private static final Map<Integer, String> ERRORS = Map.of(
            400, "Requisição que não pôde ser lida",
            401, "Sem token válido",
            403, "Sem permissão",
            404, "Não encontrado",
            422, "Dados inválidos",
            429, "Muitas requisições; veja Retry-After",
            503, "Serviço indisponível");

    private PlatformOpenApi() {
    }

    /** Anota em cada record o que pode vir nulo ou ausente: o que tem @Nullable ou NON_NULL. */
    static final class OptionalComponents implements ModelConverter {

        @Override
        public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
            if (!chain.hasNext()) {
                return null;
            }
            Schema<?> schema = chain.next().resolve(type, context, chain);
            Class<?> raw = Json.mapper().constructType(type.getType()).getRawClass();
            if (schema != null && raw.isRecord()) {
                Schema<?> model = schema.get$ref() == null
                        ? schema : context.getDefinedModels().get(schema.get$ref().substring(SCHEMAS.length()));
                if (model != null) {
                    List<String> optional = new ArrayList<>();
                    for (RecordComponent component : raw.getRecordComponents()) {
                        JsonInclude include = component.getAccessor().getAnnotation(JsonInclude.class);
                        if (component.getAnnotatedType().isAnnotationPresent(Nullable.class)
                                || include != null && include.value() == JsonInclude.Include.NON_NULL) {
                            optional.add(component.getName());
                        }
                    }
                    model.addExtension(OPTIONAL, optional);
                }
            }
            return schema;
        }
    }

    static void complete(OpenAPI api, Access access) {
        if (api.getComponents() == null) {
            api.setComponents(new Components());
        }
        requireResponseProperties(api);
        api.getComponents()
                .addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
                .addSchemas("Problem", problem())
                .addSchemas("FieldProblem", fieldProblem());
        api.getPaths().forEach((path, item) -> {
            if (path.startsWith("/api/")) {
                item.readOperationsMap().forEach((method, operation) ->
                        complete(path, method, operation, access));
            }
        });
    }

    private static void complete(String path, PathItem.HttpMethod method, Operation operation, Access access) {
        String sample = path.replaceAll("\\{[^}]+}", "00000000-0000-0000-0000-000000000000");
        boolean body = operation.getRequestBody() != null;
        List<Parameter> parameters = operation.getParameters() == null ? List.of() : operation.getParameters();
        Set<Integer> codes = new LinkedHashSet<>(List.of(429, 503));
        // Um texto qualquer é sempre aceito; um número, um id ou um cabeçalho obrigatório podem falhar.
        if (body || parameters.stream().anyMatch(PlatformOpenApi::canBeMalformed)) {
            codes.add(400);
        }
        if (body || parameters.stream().anyMatch(parameter -> "query".equals(parameter.getIn()))) {
            codes.add(422);
        }
        if (!access.allowed(method.name(), sample, null)) {
            codes.add(401);
            operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER)));
            if (!access.allowed(method.name(), sample, "USER")) {
                codes.add(403);
            }
        }
        if (path.contains("{")) {
            codes.add(404);
        }
        codes.forEach(code -> operation.getResponses().computeIfAbsent(String.valueOf(code),
                key -> new ApiResponse().description(ERRORS.get(code))));
        // Inclui as declaradas no controller, que chegam sem corpo ou com o do sucesso.
        operation.getResponses().forEach((code, response) -> {
            if (code.startsWith("4") || code.startsWith("5")) {
                response.setContent(new Content().addMediaType("application/problem+json",
                        new io.swagger.v3.oas.models.media.MediaType().schema(ref("Problem"))));
            }
        });
    }

    private static boolean canBeMalformed(Parameter parameter) {
        if ("header".equals(parameter.getIn())) {
            return true;
        }
        Schema<?> schema = parameter.getSchema();
        return schema != null && (schema.getFormat() != null || schema.getEnum() != null
                || !(Set.of("string").equals(schema.getTypes()) || "string".equals(schema.getType())));
    }

    private static void requireResponseProperties(OpenAPI api) {
        Map<String, Schema> schemas = api.getComponents().getSchemas();
        if (schemas == null) {
            return;
        }
        Set<String> answered = new HashSet<>();
        api.getPaths().values().forEach(item -> item.readOperations().forEach(operation ->
                operation.getResponses().forEach((code, response) -> {
                    if (code.startsWith("2") && response.getContent() != null) {
                        response.getContent().values().forEach(media -> reach(media.getSchema(), schemas, answered));
                    }
                })));
        schemas.forEach((name, schema) -> {
            Map<String, Object> extensions = schema.getExtensions();
            if (extensions == null || !extensions.containsKey(OPTIONAL)) {
                return;
            }
            List<?> optional = (List<?>) extensions.remove(OPTIONAL);
            if (extensions.isEmpty()) {
                schema.setExtensions(null);
            }
            if (answered.contains(name) && schema.getProperties() != null) {
                Map<?, ?> properties = schema.getProperties();
                schema.setRequired(properties.keySet().stream().map(String::valueOf)
                        .filter(property -> !optional.contains(property)).toList());
            }
        });
    }

    private static void reach(Schema<?> schema, Map<String, Schema> all, Set<String> found) {
        if (schema == null) {
            return;
        }
        if (schema.get$ref() != null) {
            String name = schema.get$ref().substring(SCHEMAS.length());
            if (found.add(name)) {
                reach(all.get(name), all, found);
            }
        }
        if (schema.getProperties() != null) {
            schema.getProperties().values().forEach(property -> reach((Schema<?>) property, all, found));
        }
        reach(schema.getItems(), all, found);
        if (schema.getAdditionalProperties() instanceof Schema<?> values) {
            reach(values, all, found);
        }
        for (List<Schema> parts : java.util.Arrays.asList(schema.getAllOf(), schema.getOneOf(), schema.getAnyOf())) {
            if (parts != null) {
                parts.forEach(part -> reach(part, all, found));
            }
        }
    }

    private static Schema<?> problem() {
        return object(List.of("title", "status", "detail", "code", "correlationId"), properties(
                "type", type("string"),
                "title", type("string"),
                "status", type("integer").format("int32"),
                "detail", type("string"),
                "code", type("string"),
                "correlationId", type("string"),
                "errors", type("array").items(ref("FieldProblem"))));
    }

    private static Schema<?> fieldProblem() {
        return object(List.of("field", "message"), properties(
                "field", type("string"),
                "message", type("string"),
                "productId", type("string").format("uuid"),
                "currentPrice", type("string")));
    }

    private static Schema<?> object(List<String> required, Map<String, Schema> properties) {
        Schema<?> schema = type("object");
        schema.setProperties(properties);
        schema.setRequired(required);
        return schema;
    }

    private static Map<String, Schema> properties(Object... pairs) {
        Map<String, Schema> properties = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            properties.put((String) pairs[i], (Schema<?>) pairs[i + 1]);
        }
        return properties;
    }

    /** O OpenAPI 3.1 escreve types, e o 3.0, type. */
    private static Schema<?> type(String name) {
        return new Schema<>().type(name).types(new LinkedHashSet<>(Set.of(name)));
    }

    private static Schema<?> ref(String name) {
        return new Schema<>().$ref(SCHEMAS + name);
    }
}
