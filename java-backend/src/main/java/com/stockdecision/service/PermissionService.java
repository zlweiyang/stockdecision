package com.stockdecision.service;

import com.stockdecision.model.PermissionRequest;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.*;

/**
 * 管理工具调用的权限请求，支持等待用户确认/拒绝。
 */
@Service
public class PermissionService {

    private final Map<String, CompletableFuture<PermissionResponse>> pendingPermissions = new ConcurrentHashMap<>();

    /**
     * 发起权限请求，阻塞等待用户响应（最多等待5分钟）
     */
    public PermissionResponse requestPermission(PermissionRequest request) throws TimeoutException {
        CompletableFuture<PermissionResponse> future = new CompletableFuture<>();
        pendingPermissions.put(request.getRequestId(), future);

        try {
            return future.get(5, TimeUnit.MINUTES);
        } catch (InterruptedException | ExecutionException e) {
            pendingPermissions.remove(request.getRequestId());
            // 超时默认拒绝
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new TimeoutException("权限请求超时: " + request.getRequestId());
        } finally {
            pendingPermissions.remove(request.getRequestId());
        }
    }

    /**
     * 用户响应权限请求
     */
    public boolean respondPermission(String requestId, String behavior) {
        CompletableFuture<PermissionResponse> future = pendingPermissions.get(requestId);
        if (future != null) {
            PermissionResponse response = new PermissionResponse();
            response.setRequestId(requestId);
            response.setBehavior(behavior);
            future.complete(response);
            return true;
        }
        return false;
    }

    /**
     * 获取等待中的权限请求（用于监控）
     */
    public boolean hasPending(String requestId) {
        return pendingPermissions.containsKey(requestId);
    }

    // ========== Inner Classes ==========

    public static class PermissionResponse {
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
