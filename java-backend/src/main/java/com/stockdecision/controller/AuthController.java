package com.stockdecision.controller;

import com.stockdecision.service.AgentService;
import com.stockdecision.service.EnvConfigService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class AuthController {

    private final EnvConfigService envConfigService;
    private final AgentService agentService;

    public AuthController(EnvConfigService envConfigService, AgentService agentService) {
        this.envConfigService = envConfigService;
        this.agentService = agentService;
    }

    @GetMapping("/check-login")
    public Map<String, Object> checkLogin() {
        Map<String, Object> envStatus = envConfigService.checkLoginStatus();
        Map<String, Object> cliStatus = agentService.checkLogin();

        // 合并结果，优先环境变量
        if (Boolean.TRUE.equals(envStatus.get("isLoggedIn"))) {
            return envStatus;
        }
        return cliStatus;
    }

    @PostMapping("/save-env-config")
    public Map<String, Object> saveEnvConfig(@RequestBody Map<String, String> config) {
        envConfigService.saveConfig(config);
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("success", true);
        result.put("message", "配置已保存（仅本次运行有效）");
        return result;
    }
}
