package com.ecommerce.identity;

import java.util.List;
import java.util.UUID;

record TokenResponse(String accessToken, String tokenType, long expiresIn, SignedInUser user) {

    record SignedInUser(UUID id, String name, String email, List<String> roles) {
    }
}
