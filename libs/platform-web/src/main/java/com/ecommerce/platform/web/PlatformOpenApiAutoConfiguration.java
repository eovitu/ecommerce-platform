package com.ecommerce.platform.web;

import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.parameters.RequestBody;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;

/** Vale para todo serviço que publica o contrato com o springdoc. */
@AutoConfiguration
@ConditionalOnClass(name = "org.springdoc.core.customizers.OpenApiCustomizer")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class PlatformOpenApiAutoConfiguration {

    @Bean
    ModelConverter optionalResponseComponents() {
        return new PlatformOpenApi.OptionalComponents();
    }

    /** A segurança vem das próprias regras do serviço, para o contrato não divergir delas. */
    @Bean
    OpenApiCustomizer platformContract(ObjectProvider<WebInvocationPrivilegeEvaluator> evaluator) {
        return api -> PlatformOpenApi.complete(api, (method, path, role) ->
                evaluator.getObject().isAllowed(null, path, method, caller(role)));
    }

    /** O springdoc não marca como obrigatório o campo de formulário que vem por @RequestParam. */
    @Bean
    OperationCustomizer requiredFormFields() {
        return (operation, handler) -> {
            RequestBody body = operation.getRequestBody();
            MediaType form = body == null || body.getContent() == null
                    ? null : body.getContent().get("multipart/form-data");
            if (form == null) {
                return operation;
            }
            body.setRequired(true);
            for (MethodParameter parameter : handler.getMethodParameters()) {
                RequestParam field = parameter.getParameterAnnotation(RequestParam.class);
                if (field != null && field.required() && field.defaultValue().equals(ValueConstants.DEFAULT_NONE)) {
                    parameter.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
                    String name = field.name().isEmpty() ? parameter.getParameterName() : field.name();
                    List<String> required = form.getSchema().getRequired();
                    if (required == null || !required.contains(name)) {
                        form.getSchema().addRequiredItem(name);
                    }
                }
            }
            return operation;
        };
    }

    private static Authentication caller(String role) {
        return role == null
                ? new AnonymousAuthenticationToken("contract", "anonymous",
                        AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"))
                : UsernamePasswordAuthenticationToken.authenticated("contract", "",
                        AuthorityUtils.createAuthorityList("ROLE_" + role));
    }
}
