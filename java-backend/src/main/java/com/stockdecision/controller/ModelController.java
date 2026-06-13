package com.stockdecision.controller;

import com.stockdecision.service.AgentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ModelController {

    private final AgentService agentService;

    public ModelController(AgentService agentService) {
        this.agentService = agentService;
    }

    @GetMapping("/models")
    public Map<String, Object> getModels() {
        List<Map<String, String>> models = agentService.getAvailableModels();
        Map<String, Object> result = new HashMap<>();
        result.put("models", models);
        result.put("default", agentService.getDefaultModel());
        return result;
    }
}
