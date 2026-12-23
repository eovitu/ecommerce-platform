package com.ecommerce.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class PlatformOpenApiTest {

    record Child(String name, @Nullable String note) {
    }

    record Answer(String id, @Nullable String cursor, @JsonInclude(JsonInclude.Include.NON_NULL) String image,
            List<Child> children) {
    }

    /** Aberto: todos; fechado: só com conta; admin: só ADMIN. */
    private static final PlatformOpenApi.Access ACCESS = (method, path, role) -> path.startsWith("/api/v1/open")
            || role != null && (!path.startsWith("/api/v1/admin") || role.equals("ADMIN"));

    @Test
    void errorResponsesAndSecurityFollowWhatEachOperationTakes() {
        Operation open = operation();
        Operation closed = operation().requestBody(new RequestBody());
        closed.getResponses().addApiResponse("409", new ApiResponse().description("Conflito"));
        Operation admin = operation().addParametersItem(
                new Parameter().name("id").in("path").schema(new Schema<>().types(Set.of("string")).format("uuid")));
        OpenAPI api = new OpenAPI().components(new Components()).paths(new Paths()
                .addPathItem("/api/v1/open", new PathItem().get(open))
                .addPathItem("/api/v1/closed", new PathItem().post(closed))
                .addPathItem("/api/v1/admin/things/{id}", new PathItem().get(admin)));

        PlatformOpenApi.complete(api, ACCESS);

        assertThat(open.getResponses().keySet()).containsExactlyInAnyOrder("200", "429", "503");
        assertThat(open.getSecurity()).isNull();
        assertThat(closed.getResponses().keySet())
                .containsExactlyInAnyOrder("200", "400", "401", "409", "422", "429", "503");
        assertThat(closed.getSecurity().getFirst()).containsKey("bearerAuth");
        assertThat(admin.getResponses().keySet())
                .containsExactlyInAnyOrder("200", "400", "401", "403", "404", "429", "503");
        ApiResponse conflict = closed.getResponses().get("409");
        assertThat(conflict.getDescription()).isEqualTo("Conflito");
        assertThat(conflict.getContent().get("application/problem+json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Problem");
        assertThat(api.getComponents().getSecuritySchemes()).containsKey("bearerAuth");
        assertThat(api.getComponents().getSchemas().get("Problem").getRequired())
                .containsExactlyInAnyOrder("title", "status", "detail", "code", "correlationId");
        assertThat(api.getComponents().getSchemas().get("FieldProblem").getProperties().keySet())
                .containsExactlyInAnyOrder("field", "message", "productId", "currentPrice");
    }

    @Test
    void responsePropertiesThatCannotBeNullAreRequired() {
        var converters = new ModelConverters(true);
        converters.addConverter(new PlatformOpenApi.OptionalComponents());
        OpenAPI api = new OpenAPI().components(new Components()).paths(new Paths());
        converters.readAll(Answer.class).forEach(api.getComponents()::addSchemas);
        api.getPaths().addPathItem("/api/v1/open", new PathItem().get(new Operation().responses(
                new ApiResponses().addApiResponse("200", new ApiResponse().content(new Content().addMediaType("*/*",
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/Answer"))))))));

        PlatformOpenApi.complete(api, ACCESS);

        Schema<?> answer = api.getComponents().getSchemas().get("Answer");
        Schema<?> child = api.getComponents().getSchemas().get("Child");
        assertThat(answer.getRequired()).containsExactlyInAnyOrder("id", "children");
        assertThat(child.getRequired()).containsExactly("name");
        assertThat(answer.getExtensions()).isNull();
    }

    private static Operation operation() {
        return new Operation().responses(new ApiResponses().addApiResponse("200", new ApiResponse()));
    }
}
