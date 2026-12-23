package com.ecommerce.identity;

import java.util.UUID;

record User(UUID id, String name, String email, String passwordHash, Role role, String phone, boolean active) {

    enum Role {
        USER, ADMIN
    }
}
