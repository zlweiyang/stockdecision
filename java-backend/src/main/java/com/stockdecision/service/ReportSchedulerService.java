package com.stockdecision.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockdecision.model.Report;
import com.stockdecision.model.ReportRun;
import com.stockdecision.repository.ReportRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 定时报告调度引擎
 *
 * 参考 OpenClaw Cron 机制设计：
 * 1. 任务持久化存储（SQLite）
 * 2. 支持三种调度类型：cron / every / once
 * 3. 独立会话执行
 * 4. 执行结果可投递到 QQ
 * 5. Gateway 进程内运行，无需外部 crontab
 *
 * AI 调用通过 AgentService (CLI) 实现
 */
@Service
public class ReportSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(ReportSchedulerService.class);

    private final ReportRepository reportRepository;
    private final QQBotService qqBotService;
    private final AgentService agentService;
    private final ObjectMapper objectMapper;

    private ThreadPoolTaskScheduler scheduler;
    private final Map<String, ScheduledFuture<?>> activeJobs = new ConcurrentHashMap<>();

    @Value("${reports.dir:data/reports}")
    private String reportsDirPath;

    /** 报告生成的 System Prompt */
    private static final String REPORT_SYSTEM_PROMPT =
            "你是一名专业的A股市场分析师和报告撰写助手。你的任务是根据用户描述生成一份专业的A股市场分析报告。\n\n" +
            "## 报告要求\n" +
            "1. 使用 WebSearch 实时获取最新市场数据，至少进行3次搜索覆盖不同维度\n" +
            "2. 报告结构清晰，包含标题、摘要、正文和结论\n" +
            "3. 数据准确可靠，引用具体数字，标注数据来源和时效\n" +
            "4. 文字简练专业，适合阅读\n" +
            "5. 未搜索到的数据请明确标注\"数据未获取\"，禁止凭空编造数据\n\n" +
            "## 输出格式\n" +
            "报告需使用以下结构：\n" +
            "# 【报告标题】\n" +
            "> 生成时间：[当前时间] | 数据来源：公开市场数据\n\n" +
            "## 📊 市场概览\n" +
            "- 主要指数表现（上证、深成指、创业板指等）\n" +
            "- 上涨/下跌家数对比\n" +
            "- 两市成交额及变化\n" +
            "- 市场情绪判断\n\n" +
            "## 🔥 热点板块\n" +
            "- 涨幅居前板块及驱动因素\n" +
            "- 资金流入方向\n" +
            "- 持续性判断\n\n" +
            "## 📉 风险提示\n" +
            "- 需关注的利空因素（至少3点）\n" +
            "- 关键观察信号\n\n" +
            "## 💡 操作建议\n" +
            "- 短期配置方向\n" +
            "- 仓位建议\n\n" +
            "每次回复结尾添加：⚠️ 基于公开数据和AI分析，不构成投资建议。";

    private static final DateTimeFormatter FILE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss");

    public ReportSchedulerService(ReportRepository reportRepository, QQBotService qqBotService,
                                   AgentService agentService, ObjectMapper objectMapper) {
        this.reportRepository = reportRepository;
        this.qqBotService = qqBotService;
        this.agentService = agentService;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(5);
        scheduler.setThreadNamePrefix("report-scheduler-");
        scheduler.initialize();

        // 从数据库加载所有活跃报告
        List<Report> reports = reportRepository.getAllReports();
        int activeCount = 0;
        for (Report report : reports) {
            if (report.getActive() == 1) {
                try {
                    scheduleReport(report);
                    activeCount++;
                } catch (Exception e) {
                    log.error("调度报告失败 [{}] {}: {}", report.getId(), report.getName(), e.getMessage());
                }
            }
        }
        log.info("定时报告调度器已启动，活跃任务: {}/{}", activeCount, reports.size());
    }

    @PreDestroy
    public void destroy() {
        for (ScheduledFuture<?> future : activeJobs.values()) {
            future.cancel(false);
        }
        activeJobs.clear();
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    // ========== 调度管理 ==========

    /**
     * 调度单个报告
     */
    public void scheduleReport(Report report) {
        unscheduleReport(report.getId());

        String jobId = report.getId();
        String scheduleType = report.getScheduleType();

        try {
            ScheduledFuture<?> future;

            switch (scheduleType) {
                case "cron":
                    // 标准 cron 表达式
                    future = scheduler.schedule(
                            () -> executeReport(jobId),
                            new CronTrigger(report.getScheduleValue(),
                                    TimeZone.getTimeZone(report.getTimezone() != null ? report.getTimezone() : "Asia/Shanghai"))
                    );
                    break;

                case "every": {
                    // 间隔时间
                    long ms = parseInterval(report.getScheduleValue());
                    future = scheduler.scheduleAtFixedRate(
                            () -> executeReport(jobId),
                            new Date(System.currentTimeMillis() + ms),
                            ms
                    );
                    break;
                }

                case "once":
                    // 一次性任务
                    Date runAt = parseDateTime(report.getScheduleValue());
                    if (runAt == null || runAt.before(new Date())) {
                        log.warn("一次性报告 {} 的调度时间已过期，立即执行", report.getName());
                        scheduler.execute(() -> executeReport(jobId));
                        return;
                    }
                    future = scheduler.schedule(() -> executeReport(jobId), runAt);
                    break;

                default:
                    throw new IllegalArgumentException("不支持的调度类型: " + scheduleType);
            }

            activeJobs.put(jobId, future);
            log.info("已调度报告: [{}] {}, 类型={}, 值={}", jobId, report.getName(), scheduleType, report.getScheduleValue());

        } catch (Exception e) {
            log.error("调度失败 [{}] {}: {}", jobId, report.getName(), e.getMessage());
        }
    }

    /**
     * 取消调度
     */
    public void unscheduleReport(String reportId) {
        ScheduledFuture<?> future = activeJobs.remove(reportId);
        if (future != null) {
            future.cancel(false);
            log.info("已取消调度: {}", reportId);
        }
    }

    // ========== 报告执行 ==========

    /**
     * 执行报告生成（带重试机制）
     */
    public Map<String, Object> executeReport(String reportId) {
        Report report = reportRepository.getReport(reportId);
        if (report == null) {
            log.error("报告不存在: {}", reportId);
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("error", "报告不存在");
            return result;
        }

        log.info("========== 开始执行报告 ==========");
        log.info("报告: [{}] {}", report.getId(), report.getName());

        int maxRetries = 3;
        long retryDelayBase = 30000; // 30秒
        String errorMsg = "";
        String status = "error";

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            String runId = (attempt == 1) ? UUID.randomUUID().toString() : reportId + "-retry-" + attempt;
            String startedAt = nowIso();

            if (attempt == 1) {
                ReportRun run = new ReportRun();
                run.setId(runId);
                run.setReportId(reportId);
                run.setStatus("running");
                run.setStartedAt(startedAt);
                reportRepository.createReportRun(run);
            }

            StringBuilder content = new StringBuilder();

            try {
                // 通过 AgentService 调用 CLI 生成报告
                content.append(agentService.generateReport(
                        report.getPrompt(),
                        report.getModel() != null ? report.getModel() : "claude-sonnet-4",
                        REPORT_SYSTEM_PROMPT
                ));

                log.info("报告生成完成，长度: {}", content.length());

                // 添加报告元信息
                String timezone = report.getTimezone() != null ? report.getTimezone() : "Asia/Shanghai";
                String nowStr = new Date().toInstant().atZone(ZoneId.of(timezone))
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                String fullReport = "📊 **" + report.getName() + "**\n" +
                        "⏰ 生成时间: " + nowStr + "\n\n" +
                        content + "\n\n---\n📌 本报告由 A股智能分析 自动生成";

                // 保存到本地文件
                String filePath = saveReportToFile(reportId, report.getName(), fullReport);
                log.info("报告已保存: {}", filePath);

                // 发送到 QQ
                if (qqBotService.isConfigured() && report.getQqTargetId() != null && !report.getQqTargetId().isEmpty()) {
                    try {
                        boolean isWakeup = "user".equals(report.getQqTargetType());
                        qqBotService.sendMessage(report.getQqTargetType(), report.getQqTargetId(),
                                fullReport, isWakeup, null, null);
                        log.info("QQ 消息已发送");
                    } catch (Exception qqErr) {
                        log.error("QQ 发送失败（报告已生成）: {}", qqErr.getMessage());
                    }
                }

                // 更新运行记录
                String finishedAt = nowIso();
                Map<String, Object> runFields = new HashMap<>();
                runFields.put("status", "success");
                runFields.put("content", fullReport);
                runFields.put("finished_at", finishedAt);
                reportRepository.updateReportRun(runId, runFields);

                // 更新报告元信息
                Map<String, Object> reportFields = new HashMap<>();
                reportFields.put("last_run_at", startedAt);
                reportFields.put("last_status", "success");
                reportFields.put("last_result", "报告生成成功 (" + content.length() + " 字符)");
                reportRepository.updateReportFields(reportId, reportFields);

                // 清理旧报告文件
                cleanupOldReports(100);

                status = "success";
                break;

            } catch (Exception err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : String.valueOf(err);
                log.error("报告执行失败 (尝试 {}/{}): {}", attempt, maxRetries, errorMsg);

                if (attempt < maxRetries) {
                    long delay = retryDelayBase * (long) Math.pow(2, attempt - 1);
                    log.info("{}s 后重试...", delay / 1000);
                    try { Thread.sleep(delay); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                    continue;
                }

                // 最终失败
                status = "error";
                String finishedAt = nowIso();
                Map<String, Object> runFields = new HashMap<>();
                runFields.put("status", "error");
                runFields.put("error", errorMsg);
                runFields.put("finished_at", finishedAt);
                reportRepository.updateReportRun(runId, runFields);

                Map<String, Object> reportFields = new HashMap<>();
                reportFields.put("last_run_at", startedAt);
                reportFields.put("last_status", "error");
                reportFields.put("last_result", errorMsg);
                reportRepository.updateReportFields(reportId, reportFields);
                break; // 跳出重试循环，由统一出口返回结果
            }
        } // end for loop

        // 一次性任务执行后自动禁用（仅成功时）
        if ("success".equals(status) && "once".equals(report.getScheduleType())) {
            Map<String, Object> fields = new HashMap<>();
            fields.put("active", 0);
            reportRepository.updateReportFields(reportId, fields);
            unscheduleReport(reportId);
        }

        log.info("========== 报告执行完成: {} ==========", status);

        Map<String, Object> result = new HashMap<>();
        result.put("success", "success".equals(status));
        if (!errorMsg.isEmpty()) result.put("error", errorMsg);
        return result;
    }

    // ========== 文件管理 ==========

    private String saveReportToFile(String reportId, String reportName, String content) {
        try {
            Path dir = getReportsDir();
            Files.createDirectories(dir);

            String timestamp = Instant.now().atZone(ZoneId.of("UTC")).format(FILE_TIME_FORMATTER);
            String safeName = reportName.replaceAll("[/\\\\?%*:|\"<>]", "-");
            if (safeName.length() > 30) safeName = safeName.substring(0, 30);
            String shortId = reportId.length() > 8 ? reportId.substring(0, 8) : reportId;
            String fileName = timestamp + "_" + safeName + "_" + shortId + ".md";

            Path filePath = dir.resolve(fileName);
            Files.write(filePath, content.getBytes(StandardCharsets.UTF_8));
            return filePath.toString();
        } catch (IOException e) {
            throw new RuntimeException("保存报告文件失败", e);
        }
    }

    public List<Map<String, Object>> listReportFiles() {
        List<Map<String, Object>> files = new ArrayList<>();
        try {
            Path dir = getReportsDir();
            if (!Files.exists(dir)) return files;

            Files.list(dir)
                    .filter(p -> p.toString().endsWith(".md"))
                    .sorted((a, b) -> {
                        try {
                            return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));
                        } catch (IOException e) {
                            return 0;
                        }
                    })
                    .forEach(p -> {
                        try {
                            Map<String, Object> info = new HashMap<>();
                            info.put("name", p.getFileName().toString());
                            info.put("path", p.toString());
                            info.put("size", Files.size(p));
                            info.put("mtime", Files.getLastModifiedTime(p).toInstant().toString());
                            files.add(info);
                        } catch (IOException ignored) {}
                    });
        } catch (IOException e) {
            log.error("列出报告文件失败", e);
        }
        return files;
    }

    public String readReportFile(String fileName) {
        try {
            Path dir = getReportsDir();
            Path filePath = dir.resolve(fileName);
            // 安全检查：防止路径遍历攻击
            if (!filePath.normalize().startsWith(dir.normalize())) return null;
            if (!Files.exists(filePath)) return null;
            return new String(Files.readAllBytes(filePath), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("读取报告文件失败: {}", fileName, e);
            return null;
        }
    }

    /**
     * 测试 QQ 消息发送
     */
    public Map<String, Object> testQQMessage(String targetType, String targetId) {
        Map<String, Object> result = new HashMap<>();
        try {
            if (!qqBotService.isConfigured()) {
                result.put("success", false);
                result.put("message", "QQ Bot 未配置。请设置环境变量 QQ_BOT_APP_ID 和 QQ_BOT_CLIENT_SECRET");
                return result;
            }

            String nowStr = new Date().toInstant().atZone(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            String testMsg = "🧪 **QQ Bot 连接测试**\n⏰ 时间: " + nowStr + "\n✅ 消息发送成功！\n\n这是来自「A股智能分析」的定时报告测试消息。";

            qqBotService.sendMessage(targetType, targetId, testMsg, "user".equals(targetType), null, null);
            result.put("success", true);
            result.put("message", "测试消息已发送");
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", e.getMessage());
        }
        return result;
    }

    private void cleanupOldReports(int keepCount) {
        List<Map<String, Object>> files = listReportFiles();
        if (files.size() > keepCount) {
            for (int i = keepCount; i < files.size(); i++) {
                try {
                    String filePath = (String) files.get(i).get("path");
                    Files.deleteIfExists(Paths.get(filePath));
                    log.info("清理旧报告: {}", files.get(i).get("name"));
                } catch (IOException e) {
                    log.error("清理报告失败", e);
                }
            }
        }
    }

    private Path getReportsDir() {
        Path dir = Paths.get(reportsDirPath);
        if (!dir.isAbsolute()) {
            dir = Paths.get(System.getProperty("user.dir")).resolve(reportsDirPath);
        }
        return dir;
    }

    // ========== 工具方法 ==========

    private long parseInterval(String interval) {
        Pattern p = Pattern.compile("^(\\d+)\\s*(m|min|h|hour|d|day)$", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(interval.trim());
        if (!m.matches()) {
            throw new IllegalArgumentException("无法解析时间间隔: " + interval);
        }
        int value = Integer.parseInt(m.group(1));
        String unit = m.group(2).toLowerCase();
        switch (unit) {
            case "m": case "min": return value * 60_000L;
            case "h": case "hour": return value * 3_600_000L;
            case "d": case "day": return value * 86_400_000L;
            default: throw new IllegalArgumentException("未知单位: " + unit);
        }
    }

    private Date parseDateTime(String isoStr) {
        try {
            return Date.from(Instant.parse(isoStr));
        } catch (Exception e) {
            log.warn("解析日期时间失败: {}", isoStr);
            return null;
        }
    }

    private String nowIso() {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
                .withZone(ZoneId.of("Asia/Shanghai"))
                .format(Instant.now());
    }
}
