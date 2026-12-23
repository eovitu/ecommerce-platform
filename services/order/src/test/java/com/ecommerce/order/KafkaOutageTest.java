package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

class KafkaOutageTest {

    abstract static class Outage extends IntegrationTest {

        @Autowired
        private KafkaListenerEndpointRegistry listeners;

        @Test
        void startsAndSellsWithTheListenerRunning() {
            assertFalse(listeners.getListenerContainers().isEmpty());
            assertTrue(listeners.getListenerContainers().stream().allMatch(container -> container.isRunning()));
            assertEquals(200, send(get("/api/v1/stock?productIds=" + UUID.randomUUID())).status());
            place(UUID.randomUUID(), product("10.00", 1), 1);
            assertEquals(2, count("outbox_event"));
        }
    }

    @Nested
    @TestPropertySource(properties = {"spring.kafka.listener.auto-startup=true",
            "spring.kafka.bootstrap-servers=127.0.0.1:1"})
    @DirtiesContext
    class Unreachable extends Outage {
    }

    @Nested
    @TestPropertySource(properties = {"spring.kafka.listener.auto-startup=true",
            "spring.kafka.bootstrap-servers=kafka.invalid:9092"})
    @DirtiesContext
    class Unresolvable extends Outage {
    }
}
