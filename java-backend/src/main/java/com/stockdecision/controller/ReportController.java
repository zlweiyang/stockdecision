package com.stockdecision.controller;

import com.stockdecision.model.Report;
import com.stockdecision.model.ReportRun;
import com.stockdecision.repository.ReportRepository;
import com.stockdecision.service.QQBotService;
import com.stockdecision.service.ReportSchedulerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api")
public class ReportController {

    private static final Logger log = LoggerFactory.getLogger(ReportController.class);

    private final ReportRepository reportRepository;
    private final ReportSchedulerService schedulerService;
    private final QQBotService qqBotService;

    public ReportController(ReportRepository reportRepository,
                            ReportSchedulerService schedulerService,
                            QQBotService qqBotService) {
        this.reportRepository = reportRepository;
        this.schedulerService = schedulerService;
        this.qqBotService = qqBotService;
    }

    /** 获取所有定时报告 */
    @GetMapping("/reports")
    public Map<String, Object> getAllReports() {
        List<Report> reports = reportRepository.getAllReports();
        // 附加最近运行记录
        for (Report report : reports) {
            List<ReportRun> runs = reportRepository.getReportRuns(report.getId(), 5);
            report.setRecentRuns(runs);
        }
        Map<String, Object> result = new HashMap<>();
        result.put("reports", reports);
        return result;
    }

    /** 获取单个报告 */
    @GetMapping("/reports/{id}")
    public Map<String, Object> getReport(@PathVariable String id) {
        Report report = reportRepository.getReport(id);
        if (report == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "报告不存在");
        }
        List<ReportRun> runs = reportRepository.getReportRuns(report.getId(), 20);
        Map<String, Object> result = new HashMap<>();
        result.put("report", report);
        result.put("runs", runs);
        return result;
    }

    /** 创建定时报告 */
    @PostMapping("/reports")
    public Map<String, Object> createReport(@RequestBody Map<String, Object> body) {
        String name = (String) body.get("name");
        String prompt = (String) body.get("prompt");
        String scheduleType = (String) body.get("schedule_type");
        String scheduleValue = (String) body.get("schedule_value");

        if (name == null || prompt == null || scheduleType == null || scheduleValue == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少必填字段: name, prompt, schedule_type, schedule_value");
        }
        if (!Arrays.asList("cron", "every", "once").contains(scheduleType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "schedule_type 必须是 cron/every/once");
        }

        Report report = new Report();
        report.setId(UUID.randomUUID().toString());
        report.setName(name);
        report.setPrompt(prompt);
        report.setScheduleType(scheduleType);
        report.setScheduleValue(scheduleValue);
        report.setTimezone((String) body.getOrDefault("timezone", "Asia/Shanghai"));
        report.setModel((String) body.getOrDefault("model", "claude-sonnet-4"));
        report.setQqTargetType((String) body.getOrDefault("qq_target_type", "group"));
        report.setQqTargetId((String) body.get("qq_target_id"));

        report = reportRepository.createReport(report);

        // 立即调度
        schedulerService.scheduleReport(report);

        log.info("创建报告: [{}] {}", report.getId(), report.getName());

        Map<String, Object> result = new HashMap<>();
        result.put("report", report);
        return result;
    }

    /** 更新定时报告 */
    @PutMapping("/reports/{id}")
    public Map<String, Object> updateReport(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Report existing = reportRepository.getReport(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "报告不存在");
        }

        // 构建更新字段
        Map<String, Object> fields = new HashMap<>();
        if (body.containsKey("name")) fields.put("name", body.get("name"));
        if (body.containsKey("prompt")) fields.put("prompt", body.get("prompt"));
        if (body.containsKey("schedule_type")) fields.put("schedule_type", body.get("schedule_type"));
        if (body.containsKey("schedule_value")) fields.put("schedule_value", body.get("schedule_value"));
        if (body.containsKey("timezone")) fields.put("timezone", body.get("timezone"));
        if (body.containsKey("model")) fields.put("model", body.get("model"));
        if (body.containsKey("qq_target_type")) fields.put("qq_target_type", body.get("qq_target_type"));
        if (body.containsKey("qq_target_id")) fields.put("qq_target_id", body.get("qq_target_id"));
        if (body.containsKey("active")) fields.put("active", body.get("active"));

        fields.put("updated_at", new Date().toInstant().toString());
        reportRepository.updateReportFields(id, fields);

        // 重新调度
        Report updated = reportRepository.getReport(id);
        if (updated.getActive() == 1) {
            schedulerService.scheduleReport(updated);
        } else {
            schedulerService.unscheduleReport(id);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("report", updated);
        return result;
    }

    /** 删除定时报告 */
    @DeleteMapping("/reports/{id}")
    public Map<String, Object> deleteReport(@PathVariable String id) {
        schedulerService.unscheduleReport(id);
        boolean success = reportRepository.deleteReport(id);
        if (!success) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "报告不存在");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        return result;
    }

    /** 立即执行报告 */
    @PostMapping("/reports/{id}/run")
    public Map<String, Object> runReport(@PathVariable String id) {
        Report report = reportRepository.getReport(id);
        if (report == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "报告不存在");
        }
        log.info("手动触发执行报告: {}", report.getName());
        return schedulerService.executeReport(id);
    }

    /** 获取报告运行历史 */
    @GetMapping("/reports/{id}/runs")
    public Map<String, Object> getReportRuns(@PathVariable String id, @RequestParam(defaultValue = "50") int limit) {
        List<ReportRun> runs = reportRepository.getReportRuns(id, limit);
        Map<String, Object> result = new HashMap<>();
        result.put("runs", runs);
        return result;
    }

    /** 获取单次运行详情 */
    @GetMapping("/reports/runs/{runId}")
    public Map<String, Object> getReportRunDetail(@PathVariable String runId) {
        ReportRun run = reportRepository.getReportRunById(runId);
        if (run == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "运行记录不存在");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("run", run);
        return result;
    }

    /** 获取本地报告文件列表 */
    @GetMapping("/reports/files")
    public Map<String, Object> listReportFiles() {
        Map<String, Object> result = new HashMap<>();
        result.put("files", schedulerService.listReportFiles());
        return result;
    }

    /** 读取报告文件 */
    @GetMapping("/reports/files/{name}")
    public String readReportFile(@PathVariable String name,
                                  @RequestParam(defaultValue = "0") int download) {
        String content = schedulerService.readReportFile(name);
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文件不存在");
        }
        // 实际下载响应头由前端处理
        return content;
    }

    /** 测试 QQ 消息发送 */
    @PostMapping("/reports/test-qq")
    public Map<String, Object> testQQ(@RequestBody Map<String, String> body) {
        String targetType = body.get("target_type");
        String targetId = body.get("target_id");
        if (targetType == null || targetId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少 target_type 或 target_id");
        }
        return schedulerService.testQQMessage(targetType, targetId);
    }

    /** QQ Bot 配置状态 */
    @GetMapping("/reports/qq-status")
    public Map<String, Object> qqStatus() {
        Map<String, Object> result = new HashMap<>();
        result.put("configured", qqBotService.isConfigured());
        result.put("hasAppId", qqBotService.getAppId() != null && !qqBotService.getAppId().isEmpty());
        result.put("hasSecret", qqBotService.getSecretMasked() != null);
        return result;
    }
}
