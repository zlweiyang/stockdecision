package com.stockdecision.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import javax.annotation.PostConstruct;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * QQ 官方机器人消息推送模块
 * 使用 QQ 开放平台 REST API 发送消息到群聊或私聊
 *
 * 重要限制：
 * - 私聊已关闭主动推送，仅支持：
 *   1. 被动回复：收到用户消息后 60 分钟内回复
 *   2. Wakeup 召回：用户互动后可发
 * - 群聊无此限制
 */
@Service
public class QQBotService {

    private static final Logger log = LoggerFactory.getLogger(QQBotService.class);

    @Value("${qq.bot.app-id:}")
    private String appId;

    @Value("${qq.bot.client-secret:}")
    private String clientSecret;

    private static final String TOKEN_URL = "https://bots.qq.com/app/getAppAccessToken";
    private static final String API_BASE = "https://api.sgroup.qq.com";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    // Token 缓存
    private String cachedToken;
    private long tokenExpiresAt;

    public QQBotService(ObjectMapper objectMapper) {
        this.restTemplate = new RestTemplate();
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        // 从环境变量补充配置
        String envAppId = System.getenv("QQ_BOT_APP_ID");
        String envSecret = System.getenv("QQ_BOT_CLIENT_SECRET");
        if (appId.isEmpty() && envAppId != null) {
            appId = envAppId;
        }
        if (clientSecret.isEmpty() && envSecret != null) {
            clientSecret = envSecret;
        }
        if (isConfigured()) {
            log.info("QQ Bot 已配置 (AppID: {}...)", appId.substring(0, Math.min(8, appId.length())));
        } else {
            log.info("QQ Bot 未配置（缺少 QQ_BOT_APP_ID 或 QQ_BOT_CLIENT_SECRET）");
        }
    }

    public boolean isConfigured() {
        return appId != null && !appId.isEmpty() && clientSecret != null && !clientSecret.isEmpty();
    }

    public String getAppId() {
        return appId;
    }

    public String getSecretMasked() {
        if (clientSecret == null || clientSecret.isEmpty()) return null;
        return clientSecret.substring(0, Math.min(4, clientSecret.length())) + "****";
    }

    /**
     * 获取 Access Token（带缓存，提前5分钟刷新）
     */
    private synchronized String getAccessToken() throws Exception {
        if (cachedToken != null && tokenExpiresAt > System.currentTimeMillis() + 60000) {
            return cachedToken;
        }

        ObjectNode body = objectMapper.createObjectNode();
        body.put("appId", appId);
        body.put("clientSecret", clientSecret);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> request = new HttpEntity<>(objectMapper.writeValueAsString(body), headers);

        ResponseEntity<JsonNode> response = restTemplate.postForEntity(TOKEN_URL, request, JsonNode.class);
        JsonNode data = response.getBody();

        if (data == null || !data.has("access_token")) {
            throw new RuntimeException("获取 QQ Bot Token 失败: " + (data != null ? data.toString() : "null"));
        }

        cachedToken = data.get("access_token").asText();
        int expiresIn = data.has("expires_in") ? data.get("expires_in").asInt() : 7200;
        tokenExpiresAt = System.currentTimeMillis() + (expiresIn - 300) * 1000L;

        log.info("QQ Bot Access Token 已获取，有效期至: {}", new Date(tokenExpiresAt));
        return cachedToken;
    }

    /**
     * 发送群聊消息
     */
    public void sendGroupMessage(String groupOpenId, String content) throws Exception {
        String token = getAccessToken();
        String url = API_BASE + "/v2/groups/" + encodeURIComponent(groupOpenId) + "/messages";

        ObjectNode body = objectMapper.createObjectNode();
        body.put("content", content);
        body.put("msg_type", 0);
        body.put("msg_id", generateMsgId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "QQBot " + token);
        HttpEntity<String> request = new HttpEntity<>(objectMapper.writeValueAsString(body), headers);

        ResponseEntity<String> response = restTemplate.postForEntity(url, request, String.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RuntimeException("发送 QQ 群消息失败: " + response.getStatusCodeValue() + " " + response.getBody());
        }

        log.info("QQ Bot 群消息已发送 -> {}, 长度: {}", groupOpenId, content.length());
    }

    /**
     * 发送私聊消息
     */
    public void sendUserMessage(String openId, String content, boolean isWakeup, String msgId, String eventId) throws Exception {
        String token = getAccessToken();
        String url = API_BASE + "/v2/users/" + encodeURIComponent(openId) + "/messages";

        ObjectNode body = objectMapper.createObjectNode();
        body.put("content", content);
        body.put("msg_type", 0);

        if (msgId != null && !msgId.isEmpty()) {
            body.put("msg_id", msgId);
        }
        if (eventId != null && !eventId.isEmpty()) {
            body.put("event_id", eventId);
        }
        if (isWakeup && (msgId == null || msgId.isEmpty()) && (eventId == null || eventId.isEmpty())) {
            body.put("is_wakeup", true);
        }
        if ((msgId == null || msgId.isEmpty()) && (eventId == null || eventId.isEmpty())) {
            body.put("msg_id", generateMsgId());
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "QQBot " + token);
        HttpEntity<String> request = new HttpEntity<>(objectMapper.writeValueAsString(body), headers);

        ResponseEntity<String> response = restTemplate.postForEntity(url, request, String.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RuntimeException("发送 QQ 私聊消息失败: " + response.getStatusCodeValue() + " " + response.getBody());
        }

        log.info("QQ Bot 私聊消息已发送 -> {}, 长度: {}, wakeup={}", openId, content.length(), isWakeup);
    }

    /**
     * 统一发消息入口
     */
    public void sendMessage(String targetType, String targetId, String content, boolean isWakeup, String msgId, String eventId) throws Exception {
        if (!isConfigured()) {
            throw new RuntimeException("QQ Bot 未配置");
        }

        // QQ 文本消息限制约 20000 字节，留余量截断
        String truncated = content;
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 19000) {
            truncated = content.substring(0, Math.min(content.length(), 18000)) + "\n\n⚠️ 报告内容过长已截断";
        }

        if ("group".equals(targetType)) {
            sendGroupMessage(targetId, truncated);
        } else {
            sendUserMessage(targetId, truncated, isWakeup, msgId, eventId);
        }
    }

    /**
     * 生成幂等消息 ID
     */
    private String generateMsgId() {
        return System.currentTimeMillis() + "_" + (int)(Math.random() * 100000000);
    }

    private String encodeURIComponent(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }

    /**
     * 清空 token 缓存（用于强制刷新）
     */
    public void clearTokenCache() {
        this.cachedToken = null;
        this.tokenExpiresAt = 0;
    }
}
