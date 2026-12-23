package com.ecommerce.identity;

import com.ecommerce.platform.web.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me")
class UserController {

    private final AccountService accounts;
    private final ClientIp clientIp;

    UserController(AccountService accounts, ClientIp clientIp) {
        this.accounts = accounts;
        this.clientIp = clientIp;
    }

    @GetMapping
    UserResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return accounts.profile(CurrentUser.from(jwt).id());
    }

    @PutMapping
    UserResponse update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateProfileRequest request) {
        return accounts.updateProfile(CurrentUser.from(jwt).id(), request);
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest http) {
        accounts.changePassword(CurrentUser.from(jwt).id(), request, clientIp.of(http));
    }
}
