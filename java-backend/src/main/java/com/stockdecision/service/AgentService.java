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

import static com.stockdecision.service.SystemPrompts.*;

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

    @Value("${codebuddy.model.default:glm-5.1}")
    private String defaultModel;

    @Value("${codebuddy.model.max-turns:30}")
    private int maxTurns;

    @Value("${codebuddy.cli.timeout-seconds:300}")
    private int cliTimeout;

    @Value("${codebuddy.cli.path:}")
    private String cliPath;

    // 默认系统提示词
    private String defaultSystemPrompt;

    // 模型列表（仅包含当前账号支持的模型）
    private static final List<Map<String, String>> AVAILABLE_MODELS = Arrays.asList(
            createModel("glm-5.1", "GLM 5.1"),
            createModel("glm-5.0", "GLM 5.0"),
            createModel("glm-5.0-turbo", "GLM 5.0 Turbo"),
            createModel("glm-5v-turbo", "GLM 5V Turbo"),
            createModel("glm-4.7", "GLM 4.7"),
            createModel("minimax-m3-play", "MiniMax M3 Play"),
            createModel("minimax-m2.7", "MiniMax M2.7"),
            createModel("minimax-m2.5", "MiniMax M2.5"),
            createModel("kimi-k2.6", "Kimi K2.6"),
            createModel("kimi-k2.5", "Kimi K2.5"),
            createModel("hy3-preview-agent", "混元 3 Preview"),
            createModel("deepseek-v4-pro", "DeepSeek V4 Pro"),
            createModel("deepseek-v4-flash", "DeepSeek V4 Flash"),
            createModel("deepseek-v3-2-volc", "DeepSeek V3.2")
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

        // 解析 codebuddy 路径
        if (cliPath == null || cliPath.isEmpty()) {
            cliPath = resolveCodebuddyPath();
        }
        log.info("CodeBuddy CLI 路径: {}", cliPath);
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
     * @param maxTurnsOverride 动态 maxTurns（<=0 则使用全局配置）
     * @param onEvent      流式事件回调，参数为 (eventType, jsonData)
     */
    public void chat(String prompt, String model, String systemPrompt, String cwd,
                     String permissionMode, List<Map<String, String>> conversationHistory,
                     int maxTurnsOverride,
                     Consumer<Map.Entry<String, String>> onEvent) throws Exception {

        String effectiveModel = model != null ? model : defaultModel;
        String effectivePrompt = systemPrompt != null ? systemPrompt : defaultSystemPrompt;
        String effectiveCwd = resolveEffectiveCwd(cwd);
        int effectiveMaxTurns = maxTurnsOverride > 0 ? maxTurnsOverride : maxTurns;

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
        Map<String, String> env = buildEnv();

        // 构建 CLI 命令
        List<String> command = new ArrayList<>();
        command.add(cliPath);
        command.add("-p");
        command.add(fullPrompt.toString());
        command.add("--model");
        command.add(effectiveModel);
        command.add("--max-turns");
        command.add(String.valueOf(effectiveMaxTurns));
        command.add("--system-prompt");
        command.add(effectivePrompt);
        command.add("--output-format");
        command.add("stream-json");

        // 权限模式处理
        if ("bypassPermissions".equals(permissionMode)) {
            command.add("--dangerously-skip-permissions");
        }

        log.info("执行 CodeBuddy CLI: model={}, turns={}, cwd={}", effectiveModel, effectiveMaxTurns, effectiveCwd);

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
                // 客户端断连时会触发此异常，属于正常情况
                if (!Thread.currentThread().isInterrupted()) {
                    log.warn("读取 CLI 输出异常: {}", e.getMessage());
                }
            }
        });

        // 等待进程结束（带超时）
        try {
            boolean finished = process.waitFor(cliTimeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                try {
                    onEvent.accept(new AbstractMap.SimpleEntry<>("error",
                            "{\"message\":\"CLI 执行超时 (" + cliTimeout + "秒)\"}"));
                } catch (Exception ignored) {}
            }
            readFuture.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log.warn("等待CLI输出线程超时");
            readFuture.cancel(true);
        } finally {
            executor.shutdownNow();
        }

        if (process.isAlive()) {
            process.destroyForcibly();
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
            String cmd = cliPath != null && !cliPath.isEmpty() ? cliPath : "codebuddy";
            ProcessBuilder pb = new ProcessBuilder(cmd, "whoami");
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

    /**
     * 解析 codebuddy CLI 的完整路径
     */
    private String resolveCodebuddyPath() {
        // 按优先级尝试多个路径
        String[] possiblePaths = {
            System.getProperty("codebuddy.path"),               // -Dcodebuddy.path=/path/to/codebuddy
            System.getenv("CODEBUDDY_PATH"),                    // 环境变量
            findInPath("codebuddy"),                            // 在 PATH 中搜索
            findNodeBin("codebuddy")                            // 在 Node.js 安装目录中搜索
        };

        for (String path : possiblePaths) {
            if (path != null && !path.isEmpty()) {
                File f = new File(path);
                if (f.exists() && f.canExecute()) {
                    return f.getAbsolutePath();
                }
            }
        }

        // 默认返回 "codebuddy"，依赖系统 PATH
        return "codebuddy";
    }

    /**
     * 在系统 PATH 中搜索可执行文件
     */
    private String findInPath(String name) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            File f = new File(dir, name);
            if (f.exists() && f.canExecute()) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    /**
     * 在常见的 Node.js 全局安装目录中搜索可执行文件
     */
    private String findNodeBin(String name) {
        String[] nodeDirs = {
            System.getProperty("user.home") + "/.workbuddy/binaries/node/versions",
            System.getProperty("user.home") + "/.nvm/versions/node",
            "/usr/local/lib/node_modules",
            "/opt/homebrew/lib/node_modules",
            "/usr/local/bin",
            "/opt/homebrew/bin"
        };

        for (String base : nodeDirs) {
            File baseDir = new File(base);
            if (baseDir.exists()) {
                if (base.contains("versions")) {
                    // 搜索所有版本的 bin 目录
                    File[] versionDirs = baseDir.listFiles();
                    if (versionDirs != null) {
                        for (File vDir : versionDirs) {
                            File binDir = new File(vDir, "bin");
                            File exe = new File(binDir, name);
                            if (exe.exists() && exe.canExecute()) {
                                return exe.getAbsolutePath();
                            }
                        }
                    }
                } else {
                    File exe = new File(base, name);
                    if (exe.exists() && exe.canExecute()) {
                        return exe.getAbsolutePath();
                    }
                }
            }
        }
        return null;
    }

    private void processCliOutput(String line, Consumer<Map.Entry<String, String>> onEvent) {
        if (line == null || line.trim().isEmpty()) return;

        // 尝试解析为 JSON 事件
        try {
            JsonNode node = objectMapper.readTree(line);
            String type = node.has("type") ? node.get("type").asText() : "unknown";

            switch (type) {
                case "assistant":
                    // 助手消息内容（含 thinking/text/tool_use 块）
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

                case "user":
                    // 工具执行结果返回（包含 tool_result 块）
                    if (node.has("message")) {
                        JsonNode msg = node.get("message");
                        if (msg.has("content")) {
                            JsonNode content = msg.get("content");
                            if (content.isArray()) {
                                for (JsonNode block : content) {
                                    processContentBlock(block, onEvent);
                                }
                            }
                        }
                    }
                    break;

                case "system":
                    // 系统消息（初始化/状态）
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
            } else if ("thinking".equals(blockType)) {
                // AI 思考过程
                String thinking = block.has("thinking") ? block.get("thinking").asText() : "";
                onEvent.accept(new AbstractMap.SimpleEntry<>("thinking",
                        "{\"content\":\"" + escapeJson(thinking) + "\"}"));
            } else if ("tool_use".equals(blockType)) {
                onEvent.accept(new AbstractMap.SimpleEntry<>("tool",
                        objectMapper.writeValueAsString(block)));
            } else if ("tool_result".equals(blockType)) {
                onEvent.accept(new AbstractMap.SimpleEntry<>("tool_result",
                        objectMapper.writeValueAsString(block)));
            } else {
                log.debug("忽略未知 content block 类型: {}", blockType);
            }
        } catch (Exception e) {
            log.warn("处理 content block 失败: {}", e.getMessage());
        }
    }

    /**
     * 解析有效的工作目录：如果 cwd 指向 java-backend 子目录，自动切换到项目根目录
     */
    private String resolveEffectiveCwd(String cwd) {
        if (cwd != null && !cwd.isEmpty()) {
            // 如果前端传了明确的工作目录，优先使用
            File dir = new File(cwd);
            if (dir.exists() && dir.isDirectory()) {
                // 如果工作目录是 java-backend，使用上级目录（项目根目录）
                if (dir.getName().equals("java-backend")) {
                    File parent = dir.getParentFile();
                    if (parent != null && parent.exists()) {
                        log.info("CWD 自动修正: {} -> {}", cwd, parent.getAbsolutePath());
                        return parent.getAbsolutePath();
                    }
                }
                return cwd;
            }
        }

        // 使用系统 user.dir
        String userDir = System.getProperty("user.dir");
        File dir = new File(userDir);
        // 如果 user.dir 是 java-backend，使用上级项目根目录
        if (dir.getName().equals("java-backend")) {
            File parent = dir.getParentFile();
            if (parent != null && parent.exists()) {
                log.info("user.dir 自动修正: {} -> {}", userDir, parent.getAbsolutePath());
                return parent.getAbsolutePath();
            }
        }
        return userDir;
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

    // ========== 报告生成（供 ReportScheduler 使用） ==========

    /**
     * 同步生成报告内容（不流式输出），返回纯文本
     */
    public String generateReport(String prompt, String model, String systemPrompt) throws Exception {
        String effectiveModel = model != null ? model : defaultModel;
        String effectivePrompt = systemPrompt != null ? systemPrompt : defaultSystemPrompt;

        // 构建 CLI 命令
        List<String> command = new ArrayList<>();
        command.add(cliPath);
        command.add("-p");
        command.add(prompt);
        command.add("--model");
        command.add(effectiveModel);
        command.add("--max-turns");
        command.add("8");
        command.add("--system-prompt");
        command.add(effectivePrompt);
        command.add("--output-format");
        command.add("stream-json");
        command.add("--dangerously-skip-permissions");

        Map<String, String> env = buildEnv();

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.environment().putAll(env);
        pb.redirectErrorStream(true);

        Process process = pb.start();

        StringBuilder content = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    JsonNode node = objectMapper.readTree(line);
                    if (node.has("type")) {
                        String type = node.get("type").asText();
                        if ("assistant".equals(type) && node.has("message")) {
                            JsonNode msg = node.get("message");
                            if (msg.has("content")) {
                                JsonNode contentNode = msg.get("content");
                                if (contentNode.isTextual()) {
                                    content.append(contentNode.asText());
                                } else if (contentNode.isArray()) {
                                    for (JsonNode block : contentNode) {
                                        if ("text".equals(block.get("type").asText()) && block.has("text")) {
                                            content.append(block.get("text").asText());
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // 非 JSON 行，忽略
                }
            }
        }

        boolean finished = process.waitFor(cliTimeout, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new RuntimeException("报告生成超时 (" + cliTimeout + "秒)");
        }

        if (process.exitValue() != 0) {
            log.warn("CodeBuddy CLI 退出码: {}", process.exitValue());
        }

        return content.toString();
    }

    /**
     * 根据分析类型和模型动态计算 maxTurns
     * 注意：maxTurns 越大，请求耗时越长。stock 类型需要多次 WebSearch，
     *       每次搜索约 10-15 秒，建议控制在 8 轮以内以保证 1-2 分钟内返回。
     */
    public int getMaxTurns(String analysisType, String model) {
        int baseTurns = 10;
        if ("stock-screen".equals(analysisType)) {
            baseTurns = 12;
        } else if ("stock".equals(analysisType)) {
            baseTurns = 7;
        } else if ("market_overview".equals(analysisType)) {
            baseTurns = 8;
        }

        if (model != null) {
            String modelLower = model.toLowerCase();
            if (modelLower.contains("opus")) {
                baseTurns = Math.max(6, baseTurns - 1);
            }
            if (modelLower.contains("flash") || modelLower.contains("turbo")) {
                baseTurns = Math.min(18, baseTurns + 3);
            }
        }

        return baseTurns;
    }

    /**
     * 根据分析类型获取对应的系统提示词
     */
    public String getSystemPromptForType(String analysisType) {
        if ("stock".equals(analysisType)) {
            return STOCK_SYSTEM_PROMPT;
        } else if ("stock-screen".equals(analysisType)) {
            return STOCK_SCREEN_SYSTEM_PROMPT;
        } else if ("market_overview".equals(analysisType)) {
            return MARKET_OVERVIEW_PROMPT;
        }
        return null; // 返回 null 表示使用默认提示词
    }

    private Map<String, String> buildEnv() {
        Map<String, String> env = new HashMap<>(System.getenv());
        Map<String, String> runtimeEnv = envConfig.getEffectiveEnv();
        for (Map.Entry<String, String> e : runtimeEnv.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                env.put(e.getKey(), e.getValue());
            }
        }
        return env;
    }
}
