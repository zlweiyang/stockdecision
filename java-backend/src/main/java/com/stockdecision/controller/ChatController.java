package com.stockdecision.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockdecision.model.Message;
import com.stockdecision.model.Session;
import com.stockdecision.model.ToolCall;
import com.stockdecision.service.AgentService;
import com.stockdecision.service.PermissionService;
import com.stockdecision.service.SessionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@RestController
@RequestMapping("/api")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final SessionService sessionService;
    private final AgentService agentService;
    private final PermissionService permissionService;
    private final ObjectMapper objectMapper;

    private final ExecutorService executor = Executors.newCachedThreadPool();

    public ChatController(SessionService sessionService, AgentService agentService,
                          PermissionService permissionService, ObjectMapper objectMapper) {
        this.sessionService = sessionService;
        this.agentService = agentService;
        this.permissionService = permissionService;
        this.objectMapper = objectMapper;
    }

    /**
     * SSE 流式聊天端点
     * 完全兼容前端 SSE EventSource 协议
     */
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@RequestBody ChatRequest request) {
        SseEmitter emitter = new SseEmitter(600_000L); // 10分钟超时
        final boolean[] emitterClosed = {false}; // 使用数组实现可变闭包

        // SSE 连接关闭时标记，避免后续发送事件抛异常
        emitter.onCompletion(() -> { emitterClosed[0] = true; log.debug("SSE 连接完成"); });
        emitter.onTimeout(() -> { emitterClosed[0] = true; log.warn("SSE 连接超时"); });
        emitter.onError(e -> { emitterClosed[0] = true; log.warn("SSE 连接异常: {}", e.getMessage()); });

        executor.execute(() -> {
            try {
                String sessionId = request.getSessionId();
                String userMessage = request.getMessage();
                String model = request.getModel();
                String systemPrompt = request.getSystemPrompt();
                String cwd = request.getCwd();
                String permissionMode = request.getPermissionMode();
                String analysisType = request.getAnalysisType();

                // 根据分析类型选择系统提示词
                String effectiveSystemPrompt = systemPrompt;
                if (effectiveSystemPrompt == null || effectiveSystemPrompt.isEmpty()) {
                    String typePrompt = agentService.getSystemPromptForType(analysisType);
                    effectiveSystemPrompt = typePrompt != null ? typePrompt : agentService.getDefaultSystemPrompt();
                }

                // 动态计算 maxTurns
                int maxTurns = agentService.getMaxTurns(analysisType, model);
                log.info("Chat: analysisType={}, maxTurns={}, model={}", analysisType, maxTurns, model);

                // 1. 获取或创建会话
                Session session;
                if (sessionId != null && !sessionId.isEmpty()) {
                    session = sessionService.getSession(sessionId);
                    if (session == null) {
                        session = new Session();
                        session.setId(sessionId);
                        session.setTitle(userMessage != null && userMessage.length() > 20 ?
                                userMessage.substring(0, 20) + "..." : userMessage);
                        if (model != null) session.setModel(model);
                        if (permissionMode != null) session.setPermissionMode(permissionMode);
                        session = sessionService.createSession(session);
                    }
                } else {
                    session = new Session();
                    session.setTitle(userMessage != null && userMessage.length() > 20 ?
                            userMessage.substring(0, 20) + "..." : userMessage);
                    if (model != null) session.setModel(model);
                    if (permissionMode != null) session.setPermissionMode(permissionMode);
                    session = sessionService.createSession(session);
                }

                // 2. 保存用户消息
                Message userMsg = new Message();
                userMsg.setSessionId(session.getId());
                userMsg.setRole("user");
                userMsg.setContent(userMessage);
                userMsg.setModel(model);
                sessionService.createMessage(userMsg);

                // 3. 预生成助手消息 ID
                final String assistantMsgId = UUID.randomUUID().toString();
                final String finalSessionId = session.getId();

                // 4. 发送 init 事件（前端解析 data.type，需匹配格式）
                Map<String, Object> initData = new HashMap<>();
                initData.put("type", "init");
                initData.put("sessionId", finalSessionId);
                initData.put("assistantMessageId", assistantMsgId);
                initData.put("model", model);
                sendEvent(emitter, initData);

                // 4.1 立即发送处理中状态，避免前端长静默等待
                sendStatus(emitter, "processing", "正在启动 AI 分析引擎...");

                // 5. 获取历史对话
                List<Map<String, String>> history = new ArrayList<>();
                List<Message> pastMessages = sessionService.getMessagesBySession(session.getId());
                for (Message m : pastMessages) {
                    if (!m.getId().equals(userMsg.getId())) {
                        Map<String, String> hm = new HashMap<>();
                        hm.put("role", m.getRole());
                        hm.put("content", m.getContent());
                        history.add(hm);
                    }
                }

                // 5.1 CLI 启动后发送搜索状态
                sendStatus(emitter, "processing", "正在搜索最新市场数据（可能需要 15-30 秒）...");

                // 6. 流式调用 AI
                final StringBuilder fullContent = new StringBuilder();
                final List<ToolCall> toolCalls = new ArrayList<>();

                agentService.chat(userMessage, model, effectiveSystemPrompt, cwd, permissionMode, history, maxTurns,
                        event -> {
                            // 客户端已断开，跳过后续事件处理
                            if (emitterClosed[0]) return;

                            try {
                                String type = event.getKey();
                                String data = event.getValue();

                                switch (type) {
                                    case "system":
                                        // CLI 系统事件（初始化、状态等），转为 status 让前端感知进度
                                        try {
                                            @SuppressWarnings("unchecked")
                                            Map<String, Object> sysMap = objectMapper.readValue(data, Map.class);
                                            String subType = sysMap.containsKey("subtype") ? (String) sysMap.get("subtype") : "";
                                            if ("init".equals(subType)) {
                                                sendStatus(emitter, "processing", "AI 模型已加载，开始分析...");
                                            }
                                        } catch (Exception ignored) {}
                                        break;

                                    case "thinking":
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> thinkMap = objectMapper.readValue(data, Map.class);
                                        thinkMap.put("type", "thinking");
                                        sendEvent(emitter, thinkMap);
                                        break;

                                    case "text":
                                        Map<String, Object> textMap = objectMapper.readValue(data, Map.class);
                                        String text = (String) textMap.get("text");
                                        fullContent.append(text);

                                        Map<String, Object> textEvent = new HashMap<>();
                                        textEvent.put("type", "text");
                                        textEvent.put("content", text);
                                        sendEvent(emitter, textEvent);
                                        break;

                                    case "tool":
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> toolData = objectMapper.readValue(data, Map.class);
                                        ToolCall tc = objectMapper.convertValue(toolData, ToolCall.class);
                                        toolCalls.add(tc);

                                        Map<String, Object> toolEvent = new HashMap<>();
                                        toolEvent.put("type", "tool");
                                        toolEvent.put("id", tc.getId());
                                        toolEvent.put("name", tc.getName());
                                        toolEvent.put("input", tc.getInput());
                                        sendEvent(emitter, toolEvent);
                                        break;

                                    case "tool_result":
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> trMap = objectMapper.readValue(data, Map.class);
                                        trMap.put("type", "tool_result");
                                        sendEvent(emitter, trMap);
                                        break;

                                    case "done":
                                        Map<String, Object> doneData = new HashMap<>();
                                        doneData.put("type", "done");
                                        doneData.put("messageId", assistantMsgId);
                                        doneData.put("sessionId", finalSessionId);
                                        doneData.put("usage", objectMapper.readTree(data));
                                        sendEvent(emitter, doneData);
                                        break;

                                    case "error":
                                        // 已在 AgentService 中构建了含 message 的 JSON
                                        String errorData = data;
                                        if (!data.startsWith("{")) {
                                            errorData = "{\"message\":\"" + escapeJsonPartial(data) + "\"}";
                                        }
                                        Map<String, Object> errMap = new HashMap<>(objectMapper.readValue(errorData, Map.class));
                                        errMap.put("type", "error");
                                        sendEvent(emitter, errMap);
                                        break;

                                    default:
                                        // 未知事件，添加 type 后透传
                                        try {
                                            @SuppressWarnings("unchecked")
                                            Map<String, Object> unknownMap = objectMapper.readValue(data, Map.class);
                                            unknownMap.put("type", type);
                                            sendEvent(emitter, unknownMap);
                                        } catch (Exception ignored) {
                                            log.debug("忽略非 JSON 事件: {}", type);
                                        }
                                }
                            } catch (IOException e) {
                                // 客户端断连，标记 emitter 已关闭
                                emitterClosed[0] = true;
                                log.debug("SSE 发送失败，客户端已断开: {}", e.getMessage());
                            } catch (Exception e) {
                                log.error("处理SSE事件失败: type={}", event.getKey(), e);
                            }
                        });

                // 7. 保存助手消息
                Message assistantMsg = new Message();
                assistantMsg.setId(assistantMsgId);
                assistantMsg.setSessionId(session.getId());
                assistantMsg.setRole("assistant");
                assistantMsg.setContent(fullContent.toString());
                assistantMsg.setModel(model);
                if (!toolCalls.isEmpty()) {
                    assistantMsg.setToolCalls(toolCalls);
                }
                sessionService.createMessage(assistantMsg);

                emitter.complete();

            } catch (Exception e) {
                log.error("Chat 处理异常", e);
                try {
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("type", "error");
                    errorData.put("message", e.getMessage() != null ? e.getMessage() : "未知错误");
                    sendEvent(emitter, errorData);
                    emitter.complete();
                } catch (IOException ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }

    /**
     * 处理工具调用权限响应
     */
    @PostMapping("/permission-response")
    public Map<String, Object> permissionResponse(@RequestBody PermissionResponseRequest request) {
        boolean handled = permissionService.respondPermission(
                request.getRequestId(), request.getBehavior());

        Map<String, Object> result = new HashMap<>();
        if (handled) {
            result.put("success", true);
            result.put("message", "权限响应已处理");
        } else {
            result.put("success", false);
            result.put("message", "未找到对应的权限请求（可能已超时）");
        }
        return result;
    }

    // ========== Helper ==========

    /**
     * 发送 SSE 事件（不带 event name，前端通过 data.type 区分）
     */
    private void sendEvent(SseEmitter emitter, Object data) throws IOException {
        emitter.send(SseEmitter.event()
                .data(objectMapper.writeValueAsString(data)));
    }

    /**
     * 发送状态更新事件，让前端感知处理进度
     */
    private void sendStatus(SseEmitter emitter, String status, String message) {
        try {
            Map<String, Object> statusData = new HashMap<>();
            statusData.put("type", "status");
            statusData.put("status", status);
            statusData.put("message", message);
            sendEvent(emitter, statusData);
        } catch (IOException e) {
            log.debug("发送 status 事件失败（客户端可能已断开）: {}", e.getMessage());
        }
    }

    /**
     * 简单的 JSON 字符串转义（仅用于错误消息）
     */
    private String escapeJsonPartial(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\")
                   .replace("\"", "\\\"")
                   .replace("\n", "\\n");
    }

    // ========== Request DTOs ==========

    public static class ChatRequest {
        private String sessionId;
        private String message;
        private String model;
        private String systemPrompt;
        private String cwd;
        private String permissionMode;
        private String analysisType;

        public String getSessionId() { return sessionId; }
        public void setSessionId(String sessionId) { this.sessionId = sessionId; }

        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }

        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }

        public String getSystemPrompt() { return systemPrompt; }
        public void setSystemPrompt(String systemPrompt) { this.systemPrompt = systemPrompt; }

        public String getCwd() { return cwd; }
        public void setCwd(String cwd) { this.cwd = cwd; }

        public String getPermissionMode() { return permissionMode; }
        public void setPermissionMode(String permissionMode) { this.permissionMode = permissionMode; }

        public String getAnalysisType() { return analysisType; }
        public void setAnalysisType(String analysisType) { this.analysisType = analysisType; }
    }

    public static class PermissionResponseRequest {
        private String requestId;
        private String behavior;  // "allow" | "deny"
        private String message;

        public String getRequestId() { return requestId; }
        public void setRequestId(String requestId) { this.requestId = requestId; }

        public String getBehavior() { return behavior; }
        public void setBehavior(String behavior) { this.behavior = behavior; }

        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
    }
}
