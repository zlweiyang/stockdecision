package com.stockdecision.repository;

import com.stockdecision.model.QQOpenId;
import com.stockdecision.model.Report;
import com.stockdecision.model.ReportRun;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class ReportRepository {

    private final DataSource dataSource;
    private static final DateTimeFormatter ISO_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
                    .withZone(ZoneId.of("Asia/Shanghai"));

    public ReportRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    // ========== Report CRUD ==========

    public List<Report> getAllReports() {
        String sql = "SELECT * FROM reports ORDER BY created_at DESC";
        List<Report> reports = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                reports.add(rowToReport(rs));
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询报告列表失败", e);
        }
        return reports;
    }

    public Report getReport(String id) {
        String sql = "SELECT * FROM reports WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rowToReport(rs);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询报告失败", e);
        }
        return null;
    }

    public Report createReport(Report report) {
        String now = nowStr();
        String sql = "INSERT INTO reports (id, name, prompt, schedule_type, schedule_value, " +
                     "timezone, model, qq_target_type, qq_target_id, active, " +
                     "last_run_at, last_status, last_result, next_run_at, created_at, updated_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, report.getId());
            ps.setString(2, report.getName());
            ps.setString(3, report.getPrompt());
            ps.setString(4, report.getScheduleType());
            ps.setString(5, report.getScheduleValue());
            ps.setString(6, report.getTimezone() != null ? report.getTimezone() : "Asia/Shanghai");
            ps.setString(7, report.getModel() != null ? report.getModel() : "claude-sonnet-4");
            ps.setString(8, report.getQqTargetType() != null ? report.getQqTargetType() : "group");
            ps.setString(9, report.getQqTargetId());
            ps.setInt(10, 1);
            ps.setString(11, null);
            ps.setString(12, null);
            ps.setString(13, null);
            ps.setString(14, null);
            ps.setString(15, now);
            ps.setString(16, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("创建报告失败", e);
        }
        report.setCreatedAt(now);
        report.setUpdatedAt(now);
        return report;
    }

    public boolean updateReport(String id, Report updates) {
        Report existing = getReport(id);
        if (existing == null) return false;

        StringBuilder sql = new StringBuilder("UPDATE reports SET updated_at = ?");
        List<Object> params = new ArrayList<>();
        params.add(nowStr());

        appendIfNotNull(sql, params, "name", updates.getName());
        appendIfNotNull(sql, params, "prompt", updates.getPrompt());
        appendIfNotNull(sql, params, "schedule_type", updates.getScheduleType());
        appendIfNotNull(sql, params, "schedule_value", updates.getScheduleValue());
        appendIfNotNull(sql, params, "timezone", updates.getTimezone());
        appendIfNotNull(sql, params, "model", updates.getModel());
        appendIfNotNull(sql, params, "qq_target_type", updates.getQqTargetType());
        appendIfNotNull(sql, params, "qq_target_id", updates.getQqTargetId());

        if (mapContainsKey(updates, "active")) {
            sql.append(", active = ?");
            params.add(updates.getActive());
        }
        appendIfNotNull(sql, params, "last_run_at", updates.getLastRunAt());
        appendIfNotNull(sql, params, "last_status", updates.getLastStatus());
        appendIfNotNull(sql, params, "last_result", updates.getLastResult());
        appendIfNotNull(sql, params, "next_run_at", updates.getNextRunAt());

        sql.append(" WHERE id = ?");
        params.add(id);

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("更新报告失败", e);
        }
    }

    /**
     * 部分更新报告字段（使用 Map）
     */
    public boolean updateReportFields(String id, Map<String, Object> fields) {
        if (fields == null || fields.isEmpty()) return false;

        StringBuilder sql = new StringBuilder("UPDATE reports SET updated_at = ?");
        List<Object> params = new ArrayList<>();
        params.add(nowStr());

        for (Map.Entry<String, Object> entry : fields.entrySet()) {
            String col = camelToSnake(entry.getKey());
            sql.append(", ").append(col).append(" = ?");
            params.add(entry.getValue());
        }

        sql.append(" WHERE id = ?");
        params.add(id);

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("更新报告失败", e);
        }
    }

    public boolean deleteReport(String id) {
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM report_runs WHERE report_id = ?")) {
                ps.setString(1, id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM reports WHERE id = ?")) {
                ps.setString(1, id);
                return ps.executeUpdate() > 0;
            }
        } catch (SQLException e) {
            throw new RuntimeException("删除报告失败", e);
        }
    }

    // ========== ReportRun CRUD ==========

    public List<ReportRun> getReportRuns(String reportId, int limit) {
        String sql = "SELECT * FROM report_runs WHERE report_id = ? ORDER BY started_at DESC LIMIT ?";
        List<ReportRun> runs = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, reportId);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    runs.add(rowToReportRun(rs));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询运行记录失败", e);
        }
        return runs;
    }

    public ReportRun getReportRunById(String runId) {
        String sql = "SELECT * FROM report_runs WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rowToReportRun(rs);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询运行记录失败", e);
        }
        return null;
    }

    public ReportRun createReportRun(ReportRun run) {
        String sql = "INSERT INTO report_runs (id, report_id, status, content, error, started_at, finished_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, run.getId());
            ps.setString(2, run.getReportId());
            ps.setString(3, run.getStatus());
            ps.setString(4, run.getContent());
            ps.setString(5, run.getError());
            ps.setString(6, run.getStartedAt());
            ps.setString(7, run.getFinishedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("创建运行记录失败", e);
        }
        return run;
    }

    public boolean updateReportRun(String id, Map<String, Object> fields) {
        if (fields == null || fields.isEmpty()) return false;

        StringBuilder sql = new StringBuilder("UPDATE report_runs SET id = id");
        List<Object> params = new ArrayList<>();

        for (Map.Entry<String, Object> entry : fields.entrySet()) {
            String col = camelToSnake(entry.getKey());
            sql.append(", ").append(col).append(" = ?");
            params.add(entry.getValue());
        }

        sql.append(" WHERE id = ?");
        params.add(id);

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("更新运行记录失败", e);
        }
    }

    // ========== QQ OpenID ==========

    public void upsertOpenId(String openid, String source, String nickname) {
        String now = nowStr();
        String sql = "INSERT INTO qq_openids (openid, source, nickname, first_seen_at, last_seen_at) " +
                     "VALUES (?, ?, ?, ?, ?) " +
                     "ON CONFLICT(openid) DO UPDATE SET " +
                     "source = excluded.source, " +
                     "nickname = COALESCE(excluded.nickname, nickname), " +
                     "last_seen_at = excluded.last_seen_at";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, openid);
            ps.setString(2, source);
            ps.setString(3, nickname);
            ps.setString(4, now);
            ps.setString(5, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("保存 OpenID 失败", e);
        }
    }

    public List<QQOpenId> getOpenIds() {
        String sql = "SELECT * FROM qq_openids ORDER BY last_seen_at DESC";
        List<QQOpenId> list = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                QQOpenId q = new QQOpenId();
                q.setId(rs.getInt("id"));
                q.setOpenid(rs.getString("openid"));
                q.setSource(rs.getString("source"));
                q.setNickname(rs.getString("nickname"));
                q.setFirstSeenAt(rs.getString("first_seen_at"));
                q.setLastSeenAt(rs.getString("last_seen_at"));
                list.add(q);
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询 OpenID 列表失败", e);
        }
        return list;
    }

    // ========== Helpers ==========

    private Report rowToReport(ResultSet rs) throws SQLException {
        Report r = new Report();
        r.setId(rs.getString("id"));
        r.setName(rs.getString("name"));
        r.setPrompt(rs.getString("prompt"));
        r.setScheduleType(rs.getString("schedule_type"));
        r.setScheduleValue(rs.getString("schedule_value"));
        r.setTimezone(rs.getString("timezone"));
        r.setModel(rs.getString("model"));
        r.setQqTargetType(rs.getString("qq_target_type"));
        r.setQqTargetId(rs.getString("qq_target_id"));
        r.setActive(rs.getInt("active"));
        r.setLastRunAt(rs.getString("last_run_at"));
        r.setLastStatus(rs.getString("last_status"));
        r.setLastResult(rs.getString("last_result"));
        r.setNextRunAt(rs.getString("next_run_at"));
        r.setCreatedAt(rs.getString("created_at"));
        r.setUpdatedAt(rs.getString("updated_at"));
        return r;
    }

    private ReportRun rowToReportRun(ResultSet rs) throws SQLException {
        ReportRun r = new ReportRun();
        r.setId(rs.getString("id"));
        r.setReportId(rs.getString("report_id"));
        r.setStatus(rs.getString("status"));
        r.setContent(rs.getString("content"));
        r.setError(rs.getString("error"));
        r.setStartedAt(rs.getString("started_at"));
        r.setFinishedAt(rs.getString("finished_at"));
        return r;
    }

    private String nowStr() {
        return ISO_FORMATTER.format(Instant.now());
    }

    private void appendIfNotNull(StringBuilder sql, List<Object> params, String column, String value) {
        if (value != null) {
            sql.append(", ").append(column).append(" = ?");
            params.add(value);
        }
    }

    private String camelToSnake(String camel) {
        StringBuilder sb = new StringBuilder();
        for (char c : camel.toCharArray()) {
            if (Character.isUpperCase(c)) {
                sb.append('_').append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private boolean mapContainsKey(Report updates, String key) {
        // 使用反射简单判断：如果字段名与key匹配且值非默认
        try {
            java.lang.reflect.Field[] fields = Report.class.getDeclaredFields();
            for (java.lang.reflect.Field f : fields) {
                if (f.getName().equals(key)) {
                    f.setAccessible(true);
                    return f.get(updates) != null;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }
}
