package com.stockdecision.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
public class HealthController {

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        Map<String, Object> result = new HashMap<>();
        result.put("status", "ok");
        result.put("service", "StockDecision Backend");
        result.put("version", "1.0.0");
        result.put("runtime", "Java " + System.getProperty("java.version"));
        return result;
    }
}
