package com.ecommerce.platform.test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EventContractTest {

    @ParameterizedTest
    @ValueSource(strings = {"product.upserted", "product.archived", "stock.availability_changed", "order.created",
            "order.paid", "order.cancelled", "order.payment_late", "order.refunded"})
    void examplesFollowTheirSchema(String type) throws Exception {
        EventContract.verify(type, EventContract.example(type));
    }

    @Test
    void priceAsNumberBreaksTheContract() throws Exception {
        String wrong = EventContract.example("product.upserted").replace("\"349.90\"", "349.90");
        assertThatThrownBy(() -> EventContract.verify("product.upserted", wrong)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("price");
    }
}
