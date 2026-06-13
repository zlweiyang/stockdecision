# StockDecision Java 后端

A股行业ETF智能分析后端服务（Java 8 + Spring Boot 2.7 + SQLite）

## 技术栈

- **Java 8**
- **Spring Boot 2.7.18**
- **SQLite** (via sqlite-jdbc)
- **Jackson** (JSON)
- **CodeBuddy CLI** (AI Agent 集成)

## 前置条件

1. **JDK 8+** 已安装
2. **Maven 3.6+** 已安装
3. **CodeBuddy CLI** 已安装并登录：
   ```bash
   npm install -g @tencent-ai/codebuddy-code
   codebuddy --help
   ```

## 快速启动

### 1. 编译运行

```bash
cd java-backend
mvn spring-boot:run
```

服务启动在 **http://localhost:8080**

### 2. 打包运行

```bash
mvn clean package -DskipTests
java -jar target/stockdecision-backend-1.0.0.jar
```

### 3. 前端开发模式

```bash
# 在项目根目录
npm run dev:client
```

前端运行在 http://localhost:5173，代理 `/api/*` 到 Java 后端 `:8080`

## API 文档

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/health` | 健康检查 |
| GET | `/api/check-login` | 检查 CodeBuddy 登录状态 |
| POST | `/api/save-env-config` | 保存环境配置（运行时） |
| GET | `/api/models` | 获取可用模型列表 |
| GET | `/api/sessions` | 获取所有会话 |
| GET | `/api/sessions/:id` | 获取会话详情（含消息） |
| POST | `/api/sessions` | 创建新会话 |
| PATCH | `/api/sessions/:id` | 更新会话 |
| DELETE | `/api/sessions/:id` | 删除会话 |
| POST | `/api/chat` | **SSE 流式聊天** |
| POST | `/api/permission-response` | 工具调用权限响应 |

## 配置说明

`application.properties`:
```properties
server.port=8080
codebuddy.model.default=claude-sonnet-4
codebuddy.model.max-turns=30
codebuddy.cli.timeout-seconds=300
```

## 项目结构

```
java-backend/
├── pom.xml
└── src/main/
    ├── java/com/stockdecision/
    │   ├── StockDecisionApplication.java  # 启动类
    │   ├── config/                        # 配置
    │   │   ├── AppConfig.java             # 线程池
    │   │   ├── DatabaseConfig.java        # SQLite 初始化
    │   │   └── WebConfig.java             # CORS
    │   ├── controller/                    # REST 控制器
    │   │   ├── HealthController.java
    │   │   ├── AuthController.java
    │   │   ├── ModelController.java
    │   │   ├── SessionController.java
    │   │   └── ChatController.java       # SSE 流式聊天
    │   ├── model/                         # 数据模型
    │   │   ├── Session.java
    │   │   ├── Message.java
    │   │   ├── ToolCall.java
    │   │   └── PermissionRequest.java
    │   ├── repository/                    # 数据访问
    │   │   └── ChatRepository.java
    │   └── service/                       # 业务逻辑
    │       ├── SessionService.java
    │       ├── AgentService.java          # CodeBuddy CLI 集成
    │       ├── PermissionService.java
    │       └── EnvConfigService.java
    └── resources/
        ├── application.properties
        ├── schema.sql                     # 数据库建表
        └── default-system-prompt.txt      # 默认系统提示词
```
