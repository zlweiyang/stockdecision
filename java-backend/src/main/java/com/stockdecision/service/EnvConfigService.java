package com.stockdecision.service;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 运行时环境变量管理（不持久化）。
 * 前端 POST /api/save-env-config 保存的配置存于此内存中。
 */
@Service
public class EnvConfigService {

    private final AtomicReference<Map<String, String>> config = new AtomicReference<>(new HashMap<>());

    public void saveConfig(Map<String, String> newConfig) {
        Map<String, String> current = new HashMap<>(config.get());
        if (newConfig != null) {
            current.putAll(newConfig);
        }
        config.set(current);
    }

    public String get(String key) {
        String envVal = System.getenv(key);
        if (envVal != null && !envVal.isEmpty()) {
            return envVal;
        }
        return config.get().getOrDefault(key, "");
    }

    public Map<String, Object> checkLoginStatus() {
        Map<String, Object> status = new HashMap<>();
        String apiKey = get("CODEBUDDY_API_KEY");
        String authToken = get("CODEBUDDY_AUTH_TOKEN");
        String internetEnv = get("CODEBUDDY_INTERNET_ENVIRONMENT");

        boolean hasKey = !apiKey.isEmpty();
        boolean hasToken = !authToken.isEmpty();

        status.put("hasApiKey", hasKey);
        status.put("hasAuthToken", hasToken);
        status.put("isLoggedIn", hasKey || hasToken);

        // 脱敏返回
        if (hasKey) {
            status.put("apiKeyMasked", mask(apiKey));
        }
        if (!internetEnv.isEmpty()) {
            status.put("internetEnvironment", internetEnv);
        }

        return status;
    }

    public Map<String, String> getEffectiveEnv() {
        Map<String, String> env = new HashMap<>();
        // 优先系统环境变量，然后运行时配置
        env.put("CODEBUDDY_API_KEY", get("CODEBUDDY_API_KEY"));
        env.put("CODEBUDDY_AUTH_TOKEN", get("CODEBUDDY_AUTH_TOKEN"));
        env.put("CODEBUDDY_INTERNET_ENVIRONMENT", get("CODEBUDDY_INTERNET_ENVIRONMENT"));
        env.put("CODEBUDDY_BASE_URL", get("CODEBUDDY_BASE_URL"));
        return env;
    }

    private String mask(String value) {
        if (value == null || value.length() <= 8) {
            return value;
        }
        return value.substring(0, 4) + "****" + value.substring(value.length() - 4);
    }
}
