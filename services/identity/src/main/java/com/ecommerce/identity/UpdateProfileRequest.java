package com.ecommerce.identity;

record UpdateProfileRequest(@PersonName String name, @Phone String phone) {
}
