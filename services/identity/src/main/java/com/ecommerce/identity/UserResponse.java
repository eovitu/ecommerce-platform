package com.ecommerce.identity;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

record UserResponse(UUID id, String name, String email, @Nullable String phone) {

    static UserResponse from(User user) {
        return new UserResponse(user.id(), user.name(), user.email(), user.phone());
    }
}
