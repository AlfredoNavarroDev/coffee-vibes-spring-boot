package com.alfredontdev.coffeevibes.shared.health;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("success", true, "message", "Coffee Vibes API running");
    }
}
