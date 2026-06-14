package com.stockdecision.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockdecision.model.QQOpenId;
import com.stockdecision.repository.ReportRepository;
import com.stockdecision.service.QQBotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api")
public class QQController {

    private static final Logger log = LoggerFactory.getLogger(QQController.class);

    private final ReportRepository reportRepository;
    private final QQBotService qqBotService;
    private final ObjectMapper objectMapper;

    public QQController(ReportRepository reportRepository, QQBotService qqBotService, ObjectMapper objectMapper) {
        this.reportRepository = reportRepository;
        this.qqBotService = qqBotService;
        this.objectMapper = objectMapper;
    }

    /**
     * QQ Bot Webhook 接收端点
     * 需要在 QQ 开放平台配置回调地址为: https://你的域名/api/qq/webhook
     * 用于捕获用户真实 OpenID
     */
    @PostMapping("/qq/webhook")
    public Map<String, Object> webhook(@RequestBody JsonNode body) {
        try {
            if (body == null || !body.has("t")) {
                // 快速返回 200
                return okResponse();
            }

            String eventType = body.get("t").asText();
            JsonNode data = body.get("d");

            // 异步处理事件
            new Thread(() -> processEvent(eventType, data)).start();

            return okResponse();
        } catch (Exception e) {
            log.error("QQ Webhook 处理失败", e);
            Map<String, Object> resp = new HashMap<>();
            resp.put("code", -1);
            resp.put("message", "bad request");
            return resp;
        }
    }

    private void processEvent(String eventType, JsonNode data) {
        try {
            log.info("QQ Webhook 事件: {}", eventType);

            if (data == null) {
                log.info("QQ Webhook 收到未知事件: {}", eventType);
                return;
            }

            // 私聊消息事件 → 捕获用户真实 OpenID
            if ("C2C_MESSAGE_CREATE".equals(eventType)) {
                JsonNode author = data.get("author");
                String openid = null;
                String nickname = "";
                if (author != null) {
                    if (author.has("id")) openid = author.get("id").asText();
                    else if (author.has("user_openid")) openid = author.get("user_openid").asText();
                    if (author.has("username")) nickname = author.get("username").asText();
                    else if (author.has("nickname")) nickname = author.get("nickname").asText();
                }

                if (openid != null) {
                    reportRepository.upsertOpenId(openid, eventType, nickname);
                    log.info("QQ Webhook ✅ 捕获用户 OpenID: {} (昵称: {})", openid, nickname.isEmpty() ? "未知" : nickname);

                    // 自动回复欢迎消息
                    sendWelcomeReply(openid, data);
                }
            }

            // 好友添加事件
            if ("FRIEND_ADD".equals(eventType)) {
                JsonNode author = data.get("author");
                String openid = null;
                if (author != null) {
                    if (author.has("id")) openid = author.get("id").asText();
                    else if (author.has("user_openid")) openid = author.get("user_openid").asText();
                }
                if (openid != null) {
                    reportRepository.upsertOpenId(openid, eventType, null);
                    log.info("QQ Webhook ✅ 用户添加好友: {}", openid);
                }
            }

            // 群 @ 消息事件
            if ("GROUP_AT_MESSAGE_CREATE".equals(eventType)) {
                JsonNode author = data.get("author");
                String groupOpenid = data.has("group_openid") ? data.get("group_openid").asText() : "";
                String memberOpenid = null;
                if (author != null) {
                    if (author.has("id")) memberOpenid = author.get("id").asText();
                    else if (author.has("member_openid")) memberOpenid = author.get("member_openid").asText();
                }
                if (memberOpenid != null) {
                    reportRepository.upsertOpenId(memberOpenid, eventType, null);
                    log.info("QQ Webhook 群成员发言 -> 群: {}, 用户: {}", groupOpenid, memberOpenid);
                }
            }

        } catch (Exception e) {
            log.error("QQ Webhook 事件处理异常: {}", e.getMessage());
        }
    }

    private void sendWelcomeReply(String openId, JsonNode data) {
        try {
            if (!qqBotService.isConfigured()) return;

            String msgId = data.has("id") ? data.get("id").asText() : null;
            String welcomeMsg = "👋 你好！我是「A股智能分析」助手。\n\n" +
                    "我已记录你的 OpenID，后续可以为你推送定时分析报告。\n\n" +
                    "💡 **当前支持的功能：**\n" +
                    "- 📊 A股市场定时分析报告\n" +
                    "- 📈 热点板块追踪\n" +
                    "- ⚠️ 风险提示\n\n" +
                    "如需配置定时报告推送，请访问管理后台。";

            qqBotService.sendMessage("user", openId, welcomeMsg, false, msgId, null);
        } catch (Exception e) {
            log.error("QQ Webhook 欢迎消息发送失败: {}", e.getMessage());
        }
    }

    /** 获取捕获的 QQ 用户 OpenID 列表 */
    @GetMapping("/qq/openids")
    public Map<String, Object> getOpenIds() {
        List<QQOpenId> openids = reportRepository.getOpenIds();
        Map<String, Object> result = new HashMap<>();
        result.put("openids", openids);
        return result;
    }

    private Map<String, Object> okResponse() {
        Map<String, Object> resp = new HashMap<>();
        resp.put("code", 0);
        resp.put("message", "ok");
        return resp;
    }
}
