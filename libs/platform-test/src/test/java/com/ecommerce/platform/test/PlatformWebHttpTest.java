package com.ecommerce.platform.test;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.web.CurrentUser;
import com.ecommerce.platform.web.PlatformSecurity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(classes = PlatformWebHttpTest.App.class)
@AutoConfigureMockMvc
@Import(TestJwtConfiguration.class)
class PlatformWebHttpTest {

    private static final UUID USER = UUID.randomUUID();

    @Autowired
    private MockMvc http;

    static String[] rejectedTokens() {
        return new String[] {TestTokens.expired(USER), TestTokens.wrongAudience(USER), TestTokens.foreignKey(USER), "x"};
    }

    @ParameterizedTest
    @MethodSource("rejectedTokens")
    void rejectsTokensThatIdentityDidNotIssueForUs(String token) throws Exception {
        http.perform(get("/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void readsIdentityFromTheToken() throws Exception {
        http.perform(get("/me").header("Authorization", "Bearer " + TestTokens.user(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(USER.toString()))
                .andExpect(jsonPath("$.admin").value(false));
        http.perform(get("/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminRuleUsesTheRolesClaim() throws Exception {
        http.perform(get("/admin").header("Authorization", "Bearer " + TestTokens.user(USER)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        http.perform(get("/admin").header("Authorization", "Bearer " + TestTokens.admin(USER)))
                .andExpect(status().isOk());
    }

    @Test
    void validationAndMalformedJsonHaveDifferentStatus() throws Exception {
        http.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        http.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void unexpectedErrorHidesInternalDetail() throws Exception {
        http.perform(get("/boom")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("segredo"))));
        http.perform(get("/nothing").header("Authorization", "Bearer " + TestTokens.user(USER)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void correlationIdIsKeptWhenValidAndReplacedWhenNot() throws Exception {
        http.perform(get("/boom").header("X-Correlation-Id", "pedido-12345"))
                .andExpect(header().string("X-Correlation-Id", "pedido-12345"))
                .andExpect(jsonPath("$.correlationId").value("pedido-12345"));
        http.perform(get("/boom").header("X-Correlation-Id", "a b\u0001<script>"))
                .andExpect(header().string("X-Correlation-Id", not(containsString("script"))));
    }

    @SpringBootApplication
    static class App {

        @Bean
        SecurityFilterChain chain(HttpSecurity http, PlatformSecurity security) {
            return security.build(http, rules -> rules.requestMatchers("/echo", "/boom").permitAll()
                    .anyRequest().authenticated());
        }

        @RestController
        static class Endpoints {

            record Name(@NotBlank String name) {
            }

            @GetMapping("/me")
            CurrentUser me(@AuthenticationPrincipal Jwt jwt) {
                return CurrentUser.from(jwt);
            }

            @GetMapping("/admin")
            @PreAuthorize("hasRole('ADMIN')")
            String admin() {
                return "ok";
            }

            @PostMapping("/echo")
            Name echo(@Valid @RequestBody Name name) {
                return name;
            }

            @GetMapping("/boom")
            String boom() {
                throw new IllegalStateException("segredo interno");
            }
        }
    }
}
