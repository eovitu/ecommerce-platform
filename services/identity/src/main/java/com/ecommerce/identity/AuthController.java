package com.ecommerce.identity;

import com.ecommerce.platform.web.CurrentUser;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final AuthService auth;
    private final RefreshCookie cookie;
    private final ClientIp clientIp;

    AuthController(AuthService auth, RefreshCookie cookie, ClientIp clientIp) {
        this.auth = auth;
        this.cookie = cookie;
        this.clientIp = clientIp;
    }

    @ApiResponse(responseCode = "409", description = "E-mail já cadastrado")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request);
    }

    @ApiResponse(responseCode = "401", description = "E-mail ou senha incorretos")
    @ResponseStatus(HttpStatus.OK)
    @PostMapping("/login")
    ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return signedIn(auth.login(request, clientIp.of(http)));
    }

    @ApiResponse(responseCode = "401", description = "Sessão inválida")
    @ResponseStatus(HttpStatus.OK)
    @PostMapping("/refresh")
    ResponseEntity<TokenResponse> refresh(
            @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
        return signedIn(auth.refresh(refreshToken));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt) {
        auth.logout(CurrentUser.from(jwt).id());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.cleared()).build();
    }

    private ResponseEntity<TokenResponse> signedIn(AuthService.SignedIn result) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.of(result.refreshToken(), result.cookieLifetime()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(result.body());
    }
}
