package com.ecommerce.order;

import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StockController {

    private final StockService stock;

    public StockController(StockService stock) {
        this.stock = stock;
    }

    @GetMapping("/api/v1/stock")
    public StockAvailabilityList availability(@RequestParam List<UUID> productIds) {
        return stock.availability(productIds);
    }
}
