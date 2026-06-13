package com.stockdecision.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockdecision.model.Message;
import com.stockdecision.model.Session;
import com.stockdecision.model.ToolCall;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Repository
public class ChatRepository {

    private final DataSource dataSource;
    private final ObjectMapper objectMapper;
    private static final DateTimeFormatter ISO_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
                    .withZone(ZoneId.of("Asia/Shanghai"));

    public ChatRepository(DataSource dataSource, ObjectMapper objectMapper) {
        this.dataSource = dataSource;
        this.objectMapper = objectMapper;
    }

    // ========== Session CRUD ==========

    public List<Session> getAllSessions() {
        String sql = "SELECT s.*, (SELECT COUNT(*) FROM messages m WHERE m.session_id = s.id) AS message_count " +
                     "FROM sessions s ORDER BY s.updated_at DESC";
        List<Session> sessions = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                sessions.add(rowToSession(rs, true));
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询会话列表失败", e);
        }
        return sessions;
    }

    public Session getSession(String id) {
        String sql = "SELECT s.*, (SELECT COUNT(*) FROM messages m WHERE m.session_id = s.id) AS message_count " +
                     "FROM sessions s WHERE s.id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Session session = rowToSession(rs, true);
                    session.setMessages(getMessagesBySession(id));
                    return session;
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询会话失败", e);
        }
        return null;
    }

    public Session createSession(Session session) {
        String now = now();
        if (session.getId() == null) {
            session.setId(UUID.randomUUID().toString());
        }
        if (session.getTitle() == null) {
            session.setTitle("新对话");
        }
        if (session.getModel() == null) {
            session.setModel("claude-sonnet-4");
        }
        if (session.getPermissionMode() == null) {
            session.setPermissionMode("default");
        }
        session.setCreatedAt(now);
        session.setUpdatedAt(now);

        String sql = "INSERT INTO sessions (id, title, model, agent_id, sdk_session_id, permission_mode, created_at, updated_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, session.getId());
            ps.setString(2, session.getTitle());
            ps.setString(3, session.getModel());
            ps.setString(4, session.getAgentId());
            ps.setString(5, session.getSdkSessionId());
            ps.setString(6, session.getPermissionMode());
            ps.setString(7, session.getCreatedAt());
            ps.setString(8, session.getUpdatedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("创建会话失败", e);
        }
        return session;
    }

    public Session updateSession(String id, Session updates) {
        StringBuilder sql = new StringBuilder("UPDATE sessions SET updated_at = ?");
        List<Object> params = new ArrayList<>();
        params.add(now());

        if (updates.getTitle() != null) {
            sql.append(", title = ?");
            params.add(updates.getTitle());
        }
        if (updates.getModel() != null) {
            sql.append(", model = ?");
            params.add(updates.getModel());
        }
        if (updates.getSdkSessionId() != null) {
            sql.append(", sdk_session_id = ?");
            params.add(updates.getSdkSessionId());
        }
        if (updates.getPermissionMode() != null) {
            sql.append(", permission_mode = ?");
            params.add(updates.getPermissionMode());
        }
        sql.append(" WHERE id = ?");
        params.add(id);

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("更新会话失败", e);
        }
        return getSession(id);
    }

    public void deleteSession(String id) {
        // 先删消息再删会话
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM messages WHERE session_id = ?")) {
                ps.setString(1, id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sessions WHERE id = ?")) {
                ps.setString(1, id);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new RuntimeException("删除会话失败", e);
        }
    }

    // ========== Message CRUD ==========

    public List<Message> getMessagesBySession(String sessionId) {
        String sql = "SELECT * FROM messages WHERE session_id = ? ORDER BY created_at ASC";
        List<Message> messages = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    messages.add(rowToMessage(rs));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询消息失败", e);
        }
        return messages;
    }

    public Message createMessage(Message message) {
        if (message.getId() == null) {
            message.setId(UUID.randomUUID().toString());
        }
        if (message.getCreatedAt() == null) {
            message.setCreatedAt(now());
        }

        String sql = "INSERT INTO messages (id, session_id, role, content, model, tool_calls, created_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, message.getId());
            ps.setString(2, message.getSessionId());
            ps.setString(3, message.getRole());
            ps.setString(4, message.getContent() != null ? message.getContent() : "");
            ps.setString(5, message.getModel());
            ps.setString(6, message.getToolCalls() != null ?
                    objectMapper.writeValueAsString(message.getToolCalls()) : null);
            ps.setString(7, message.getCreatedAt());
            ps.executeUpdate();

            // 更新会话的 updated_at
            updateSessionTimestamp(message.getSessionId());
        } catch (SQLException | JsonProcessingException e) {
            throw new RuntimeException("创建消息失败", e);
        }
        return message;
    }

    public List<Message> createMessages(List<Message> messages) {
        List<Message> result = new ArrayList<>();
        for (Message msg : messages) {
            result.add(createMessage(msg));
        }
        return result;
    }

    public void updateMessage(String id, Message updates) {
        StringBuilder sql = new StringBuilder("UPDATE messages SET id = id");
        List<Object> params = new ArrayList<>();

        if (updates.getContent() != null) {
            sql.append(", content = ?");
            params.add(updates.getContent());
        }
        if (updates.getToolCalls() != null) {
            sql.append(", tool_calls = ?");
            try {
                params.add(objectMapper.writeValueAsString(updates.getToolCalls()));
            } catch (JsonProcessingException e) {
                throw new RuntimeException("序列化工具调用失败", e);
            }
        }
        sql.append(" WHERE id = ?");
        params.add(id);

        if (params.isEmpty()) return;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("更新消息失败", e);
        }
    }

    public void deleteMessage(String id) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM messages WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("删除消息失败", e);
        }
    }

    // ========== Helper Methods ==========

    private void updateSessionTimestamp(String sessionId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE sessions SET updated_at = ? WHERE id = ?")) {
            ps.setString(1, now());
            ps.setString(2, sessionId);
            ps.executeUpdate();
        } catch (SQLException e) {
            // ignore
        }
    }

    private String now() {
        return ISO_FORMATTER.format(Instant.now());
    }

    private Session rowToSession(ResultSet rs, boolean hasMessageCount) throws SQLException {
        Session s = new Session();
        s.setId(rs.getString("id"));
        s.setTitle(rs.getString("title"));
        s.setModel(rs.getString("model"));
        s.setAgentId(rs.getString("agent_id"));
        s.setSdkSessionId(rs.getString("sdk_session_id"));
        s.setPermissionMode(rs.getString("permission_mode"));
        s.setCreatedAt(rs.getString("created_at"));
        s.setUpdatedAt(rs.getString("updated_at"));
        if (hasMessageCount) {
            try {
                s.setMessageCount(rs.getInt("message_count"));
            } catch (SQLException ignored) {}
        }
        return s;
    }

    private Message rowToMessage(ResultSet rs) throws SQLException {
        Message m = new Message();
        m.setId(rs.getString("id"));
        m.setSessionId(rs.getString("session_id"));
        m.setRole(rs.getString("role"));
        m.setContent(rs.getString("content"));
        m.setModel(rs.getString("model"));
        m.setCreatedAt(rs.getString("created_at"));

        String toolCallsJson = rs.getString("tool_calls");
        if (toolCallsJson != null && !toolCallsJson.isEmpty()) {
            try {
                List<ToolCall> toolCalls = objectMapper.readValue(
                        toolCallsJson, new TypeReference<List<ToolCall>>() {});
                m.setToolCalls(toolCalls);
            } catch (JsonProcessingException ignored) {}
        }
        return m;
    }
}
