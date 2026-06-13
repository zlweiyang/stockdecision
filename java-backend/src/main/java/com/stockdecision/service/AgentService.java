package com.stockdecision.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 通过调用 CodeBuddy CLI 实现 Agent SDK 功能。
 * 使用 ProcessBuilder 执行 codebuddy 命令并通过管道读取流式输出。
 */
@Service
public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    private final EnvConfigService envConfig;
    private final PermissionService permissionService;
    private final ObjectMapper objectMapper;

    @Value("${codebuddy.model.default:claude-sonnet-4}")
    private String defaultModel;

    @Value("${codebuddy.model.max-turns:30}")
    private int maxTurns;

    @Value("${codebuddy.cli.timeout-seconds:300}")
    private int cliTimeout;

    // 默认系统提示词
    private String defaultSystemPrompt;

    // 模型列表
    private static final List<Map<String, String>> AVAILABLE_MODELS = Arrays.asList(
            createModel("claude-sonnet-4", "Claude Sonnet 4"),
            createModel("claude-opus-4", "Claude Opus 4"),
            createModel("claude-3.5-sonnet", "Claude 3.5 Sonnet"),
            createModel("claude-3.5-haiku", "Claude 3.5 Haiku"),
            createModel("deepseek-v3", "DeepSeek V3"),
            createModel("deepseek-r1", "DeepSeek R1"),
            createModel("gemini-2.5-pro", "Gemini 2.5 Pro"),
            createModel("gemini-2.5-flash", "Gemini 2.5 Flash"),
            createModel("gpt-5", "GPT-5"),
            createModel("gpt-5-mini", "GPT-5 Mini"),
            createModel("gpt-5-nano", "GPT-5 Nano"),
            createModel("hunyuan-2.0-instruct", "混元 2.0")
    );

    public AgentService(EnvConfigService envConfig, PermissionService permissionService, ObjectMapper objectMapper) {
        this.envConfig = envConfig;
        this.permissionService = permissionService;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        // 从 classpath 加载默认系统提示词
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("default-system-prompt.txt")) {
            if (is != null) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
                this.defaultSystemPrompt = sb.toString().trim();
                log.info("默认系统提示词加载成功，长度: {} 字符", defaultSystemPrompt.length());
            } else {
                log.warn("未找到 default-system-prompt.txt，使用内置提示词");
                this.defaultSystemPrompt = buildDefaultPrompt();
            }
        } catch (IOException e) {
            log.error("加载默认系统提示词失败", e);
            this.defaultSystemPrompt = buildDefaultPrompt();
        }
    }

    public String getDefaultSystemPrompt() {
        return defaultSystemPrompt;
    }

    public List<Map<String, String>> getAvailableModels() {
        return new ArrayList<>(AVAILABLE_MODELS);
    }

    public String getDefaultModel() {
        return defaultModel;
    }

    /**
     * 流式执行 Agent 对话，通过 consumer 回调输出 SSE 事件
     *
     * @param prompt       用户消息
     * @param model        模型名称
     * @param systemPrompt 系统提示词（null 则使用默认）
     * @param cwd          工作目录
     * @param permissionMode 权限模式
     * @param conversationHistory 历史对话
     * @param onEvent      流式事件回调，参数为 (eventType, jsonData)
     */
    public void chat(String prompt, String model, String systemPrompt, String cwd,
                     String permissionMode, List<Map<String, String>> conversationHistory,
                     Consumer<Map.Entry<String, String>> onEvent) throws Exception {

        String effectiveModel = model != null ? model : defaultModel;
        String effectivePrompt = systemPrompt != null ? systemPrompt : defaultSystemPrompt;
        String effectiveCwd = cwd != null ? cwd : System.getProperty("user.dir");

        // 构建完整提示词（含历史记录）
        StringBuilder fullPrompt = new StringBuilder();

        // 添加历史对话
        if (conversationHistory != null && !conversationHistory.isEmpty()) {
            for (Map<String, String> msg : conversationHistory) {
                String role = msg.get("role");
                String content = msg.get("content");
                if ("user".equals(role)) {
                    fullPrompt.append("用户: ").append(content).append("\n\n");
                } else if ("assistant".equals(role)) {
                    fullPrompt.append("助手: ").append(content).append("\n\n");
                }
            }
        }
        // 添加当前消息
        fullPrompt.append("用户: ").append(prompt).append("\n\n助手: ");

        // 构建环境变量
        Map<String, String> env = new HashMap<>(System.getenv());
        Map<String, String> runtimeEnv = envConfig.getEffectiveEnv();
        for (Map.Entry<String, String> e : runtimeEnv.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                env.put(e.getKey(), e.getValue());
            }
        }

        // 构建 CLI 命令
        List<String> command = new ArrayList<>();
        command.add("codebuddy");
        command.add("-p");
        command.add(fullPrompt.toString());
        command.add("--model");
        command.add(effectiveModel);
        command.add("--max-turns");
        command.add(String.valueOf(maxTurns));
        command.add("--system-prompt");
        command.add(effectivePrompt);
        command.add("--output-format");
        command.add("stream-json");

        // 权限模式处理
        if ("bypassPermissions".equals(permissionMode)) {
            command.add("--dangerously-skip-permissions");
        }

        log.info("执行 CodeBuddy CLI: model={}, turns={}, cwd={}", effectiveModel, maxTurns, effectiveCwd);

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(new File(effectiveCwd));
        pb.environment().putAll(env);
        pb.redirectErrorStream(true);

        Process process = pb.start();

        // 异步读取输出
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> readFuture = executor.submit(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    processCliOutput(line, onEvent);
                }
            } catch (IOException e) {
                log.error("读取 CLI 输出失败", e);
                onEvent.accept(new AbstractMap.SimpleEntry<>("error",
                        "{\"message\":\"读取输出失败: " + escapeJson(e.getMessage()) + "\"}"));
            }
        });

        // 等待进程结束（带超时）
        try {
            boolean finished = process.waitFor(cliTimeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                onEvent.accept(new AbstractMap.SimpleEntry<>("error",
                        "{\"message\":\"CLI 执行超时 (" + cliTimeout + "秒)\"}"));
            }
            readFuture.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log.warn("等待CLI输出线程超时");
            readFuture.cancel(true);
        } finally {
            executor.shutdownNow();
        }

        int exitCode = process.exitValue();
        if (exitCode != 0) {
            log.warn("CodeBuddy CLI 退出码: {}", exitCode);
        }
    }

    /**
     * 检查 CodeBuddy CLI 是否已安装并登录
     */
    public Map<String, Object> checkLogin() {
        Map<String, Object> result = new HashMap<>();

        // 检查环境变量
        String apiKey = envConfig.get("CODEBUDDY_API_KEY");
        String authToken = envConfig.get("CODEBUDDY_AUTH_TOKEN");
        String internetEnv = envConfig.get("CODEBUDDY_INTERNET_ENVIRONMENT");

        if (!apiKey.isEmpty() || !authToken.isEmpty()) {
            result.put("isLoggedIn", true);
            result.put("hasApiKey", !apiKey.isEmpty());
            result.put("hasAuthToken", !authToken.isEmpty());
            if (!apiKey.isEmpty()) {
                result.put("apiKeyMasked", mask(apiKey));
            }
            if (!authToken.isEmpty()) {
                result.put("authTokenMasked", mask(authToken));
            }
            result.put("internetEnvironment", internetEnv);
            result.put("method", "environment");
            return result;
        }

        // 检查 CLI 登录状态
        try {
            ProcessBuilder pb = new ProcessBuilder("codebuddy", "whoami");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line);
                }
            }
            int exitCode = p.waitFor();
            if (exitCode == 0 && output.toString().contains("@")) {
                result.put("isLoggedIn", true);
                result.put("cliUser", output.toString().trim());
                result.put("method", "cli");
            } else {
                result.put("isLoggedIn", false);
                result.put("method", "none");
            }
        } catch (Exception e) {
            result.put("isLoggedIn", false);
            result.put("error", e.getMessage());
            result.put("method", "none");
        }

        return result;
    }

    // ========== Private Methods ==========

    private void processCliOutput(String line, Consumer<Map.Entry<String, String>> onEvent) {
        if (line == null || line.trim().isEmpty()) return;

        // 尝试解析为 JSON 事件
        try {
            JsonNode node = objectMapper.readTree(line);
            String type = node.has("type") ? node.get("type").asText() : "unknown";

            switch (type) {
                case "assistant":
                    // 助手消息内容
                    if (node.has("message")) {
                        JsonNode msg = node.get("message");
                        if (msg.has("content")) {
                            JsonNode content = msg.get("content");
                            if (content.isArray()) {
                                for (JsonNode block : content) {
                                    processContentBlock(block, onEvent);
                                }
                            } else if (content.isTextual()) {
                                onEvent.accept(new AbstractMap.SimpleEntry<>("text",
                                        "{\"text\":\"" + escapeJson(content.asText()) + "\"}"));
                            }
                        }
                    }
                    break;

                case "system":
                    // 系统消息（初始化）
                    onEvent.accept(new AbstractMap.SimpleEntry<>("system", objectMapper.writeValueAsString(node)));
                    break;

                case "result":
                    // 完成结果
                    onEvent.accept(new AbstractMap.SimpleEntry<>("done", objectMapper.writeValueAsString(node)));
                    break;

                default:
                    // 未知类型的消息，尝试作为文本处理
                    if (node.has("text")) {
                        onEvent.accept(new AbstractMap.SimpleEntry<>("text",
                                "{\"text\":\"" + escapeJson(node.get("text").asText()) + "\"}"));
                    } else {
                        // 完整事件透传
                        onEvent.accept(new AbstractMap.SimpleEntry<>(type, line));
                    }
            }
        } catch (Exception e) {
            // 非 JSON 输出，作为纯文本
            onEvent.accept(new AbstractMap.SimpleEntry<>("text",
                    "{\"text\":\"" + escapeJson(line) + "\"}"));
        }
    }

    private void processContentBlock(JsonNode block, Consumer<Map.Entry<String, String>> onEvent) {
        try {
            String blockType = block.has("type") ? block.get("type").asText() : "text";

            if ("text".equals(blockType)) {
                String text = block.has("text") ? block.get("text").asText() : "";
                onEvent.accept(new AbstractMap.SimpleEntry<>("text",
                        "{\"text\":\"" + escapeJson(text) + "\"}"));
            } else if ("tool_use".equals(blockType)) {
                onEvent.accept(new AbstractMap.SimpleEntry<>("tool",
                        objectMapper.writeValueAsString(block)));
            }
        } catch (Exception e) {
            log.warn("处理 content block 失败: {}", e.getMessage());
        }
    }

    private String escapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\")
                   .replace("\"", "\\\"")
                   .replace("\n", "\\n")
                   .replace("\r", "\\r")
                   .replace("\t", "\\t");
    }

    private String mask(String value) {
        if (value == null || value.length() <= 8) return value;
        return value.substring(0, 4) + "****" + value.substring(value.length() - 4);
    }

    private static Map<String, String> createModel(String id, String name) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("modelId", id);
        m.put("name", name);
        return m;
    }

    @SuppressWarnings("unchecked")
    private String buildDefaultPrompt() {
        return "你是一个专业的A股行业ETF分析决策助手。\n\n" +
               "核心能力:\n" +
               "1. 分析A股各行业ETF的技术面和资金面\n" +
               "2. 给出明确的买入/卖出/观望建议\n" +
               "3. 结合宏观经济和政策面进行综合研判\n\n" +
               "输出格式: 必须包含🎯操作建议，明确给出买入/卖出/观望决策。";
    }
}
