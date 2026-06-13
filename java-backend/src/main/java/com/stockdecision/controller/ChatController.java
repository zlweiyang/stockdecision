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

        executor.execute(() -> {
            try {
                String sessionId = request.getSessionId();
                String userMessage = request.getMessage();
                String model = request.getModel();
                String systemPrompt = request.getSystemPrompt();
                String cwd = request.getCwd();
                String permissionMode = request.getPermissionMode();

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

                // 3. 发送 init 事件（同步 sessionId 和 messageId 给前端）
                Map<String, Object> initData = new HashMap<>();
                initData.put("sessionId", session.getId());
                initData.put("messageId", userMsg.getId());
                sendEvent(emitter, "init", initData);

                // 4. 获取历史对话
                List<Map<String, String>> history = new ArrayList<>();
                List<Message> pastMessages = sessionService.getMessagesBySession(session.getId());
                // 排除刚添加的用户消息
                for (Message m : pastMessages) {
                    if (!m.getId().equals(userMsg.getId())) {
                        Map<String, String> hm = new HashMap<>();
                        hm.put("role", m.getRole());
                        hm.put("content", m.getContent());
                        history.add(hm);
                    }
                }

                // 5. 流式调用 AI
                final StringBuilder fullContent = new StringBuilder();
                final List<ToolCall> toolCalls = new ArrayList<>();
                final String assistantMsgId = UUID.randomUUID().toString();
                final String finalSessionId = session.getId();

                agentService.chat(userMessage, model, systemPrompt, cwd, permissionMode, history,
                        event -> {
                            try {
                                String type = event.getKey();
                                String data = event.getValue();

                                switch (type) {
                                    case "text":
                                        // 累积文本内容
                                        Map<String, Object> textData = objectMapper.readValue(
                                                data, Map.class);
                                        String text = (String) textData.get("text");
                                        fullContent.append(text);

                                        Map<String, Object> textEvent = new HashMap<>();
                                        textEvent.put("text", text);
                                        textEvent.put("messageId", assistantMsgId);
                                        sendEvent(emitter, "text", textEvent);
                                        break;

                                    case "tool":
                                        // 工具调用
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> toolData = objectMapper.readValue(
                                                data, Map.class);
                                        ToolCall tc = objectMapper.convertValue(toolData, ToolCall.class);
                                        toolCalls.add(tc);

                                        Map<String, Object> toolEvent = new HashMap<>();
                                        toolEvent.put("toolCall", tc);
                                        toolEvent.put("messageId", assistantMsgId);
                                        sendEvent(emitter, "tool", toolEvent);
                                        break;

                                    case "tool_result":
                                        // 工具结果
                                        sendEvent(emitter, "tool_result", data);
                                        break;

                                    case "system":
                                        // 系统消息（包含 session_id 等信息）
                                        sendEvent(emitter, "init", data);
                                        break;

                                    case "done":
                                        // AI 完成
                                        Map<String, Object> doneData = new HashMap<>();
                                        doneData.put("messageId", assistantMsgId);
                                        doneData.put("sessionId", finalSessionId);
                                        doneData.put("usage", objectMapper.readTree(data));
                                        sendEvent(emitter, "done", doneData);
                                        break;

                                    case "error":
                                        sendEvent(emitter, "error", data);
                                        break;

                                    default:
                                        // 其他事件透传
                                        sendEvent(emitter, type, data);
                                }
                            } catch (Exception e) {
                                log.error("处理SSE事件失败: type={}", event.getKey(), e);
                                try {
                                    sendEvent(emitter, "error",
                                            "{\"message\":\"" + e.getMessage() + "\"}");
                                } catch (IOException ignored) {}
                            }
                        });

                // 6. 保存助手消息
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

                // 7. 更新 SDK session ID（如果 CLI 返回了）
                // 注：CLI 模式下 SDK session ID 可能不适用

                emitter.complete();

            } catch (Exception e) {
                log.error("Chat 处理异常", e);
                try {
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("message", e.getMessage() != null ? e.getMessage() : "未知错误");
                    sendEvent(emitter, "error", errorData);
                    emitter.complete();
                } catch (IOException ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        emitter.onCompletion(() -> log.debug("SSE 连接完成"));
        emitter.onTimeout(() -> log.warn("SSE 连接超时"));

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

    private void sendEvent(SseEmitter emitter, String event, Object data) throws IOException {
        emitter.send(SseEmitter.event()
                .name(event)
                .data(objectMapper.writeValueAsString(data)));
    }

    private void sendEvent(SseEmitter emitter, String event, String data) throws IOException {
        emitter.send(SseEmitter.event()
                .name(event)
                .data(data));
    }

    // ========== Request DTOs ==========

    public static class ChatRequest {
        private String sessionId;
        private String message;
        private String model;
        private String systemPrompt;
        private String cwd;
        private String permissionMode;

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
