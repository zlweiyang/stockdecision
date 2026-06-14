package com.stockdecision.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class Report {
    private String id;
    private String name;
    private String prompt;
    private String scheduleType;    // cron / every / once
    private String scheduleValue;
    private String timezone;
    private String model;
    private String qqTargetType;    // group / user
    private String qqTargetId;
    private int active;             // 0 or 1
    private String lastRunAt;
    private String lastStatus;
    private String lastResult;
    private String nextRunAt;
    private String createdAt;
    private String updatedAt;
    
    // 非持久化字段
    private List<ReportRun> recentRuns;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }

    public String getScheduleType() { return scheduleType; }
    public void setScheduleType(String scheduleType) { this.scheduleType = scheduleType; }

    public String getScheduleValue() { return scheduleValue; }
    public void setScheduleValue(String scheduleValue) { this.scheduleValue = scheduleValue; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public String getQqTargetType() { return qqTargetType; }
    public void setQqTargetType(String qqTargetType) { this.qqTargetType = qqTargetType; }

    public String getQqTargetId() { return qqTargetId; }
    public void setQqTargetId(String qqTargetId) { this.qqTargetId = qqTargetId; }

    public int getActive() { return active; }
    public void setActive(int active) { this.active = active; }

    public String getLastRunAt() { return lastRunAt; }
    public void setLastRunAt(String lastRunAt) { this.lastRunAt = lastRunAt; }

    public String getLastStatus() { return lastStatus; }
    public void setLastStatus(String lastStatus) { this.lastStatus = lastStatus; }

    public String getLastResult() { return lastResult; }
    public void setLastResult(String lastResult) { this.lastResult = lastResult; }

    public String getNextRunAt() { return nextRunAt; }
    public void setNextRunAt(String nextRunAt) { this.nextRunAt = nextRunAt; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    public List<ReportRun> getRecentRuns() { return recentRuns; }
    public void setRecentRuns(List<ReportRun> recentRuns) { this.recentRuns = recentRuns; }
}
