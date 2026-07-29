/**
 * 类型定义
 */

export type PermissionMode = 'default' | 'acceptEdits' | 'plan' | 'bypassPermissions';

export interface Model {
  modelId: string;
  name: string;
  description?: string;
}

export interface ToolCall {
  id: string;
  name: string;
  input?: Record<string, unknown>;
  status: 'running' | 'completed' | 'error';
  result?: string;
  isError?: boolean;
}

/**
 * 内容块类型 - 支持文字、思考过程、工具调用按顺序排列
 */
export type ContentBlock = 
  | { type: 'text'; text: string }
  | { type: 'thinking'; content: string }
  | { type: 'tool_use'; toolCall: ToolCall };

/**
 * 执行阶段
 */
export type ExecutionPhase = 'init' | 'thinking' | 'executing' | 'reporting' | 'done';

export interface Message {
  id: string;
  role: 'user' | 'assistant';
  content: string;  // 保留用于兼容，存储纯文本摘要
  model?: string;
  timestamp: Date;
  isStreaming?: boolean;
  statusText?: string;  // 当前处理状态文本（如"正在搜索数据..."）
  toolCalls?: ToolCall[];  // 保留用于兼容
  contentBlocks?: ContentBlock[];  // 新增：按顺序排列的内容块
}

export interface Session {
  id: string;
  title: string;
  model: string;
  agentId?: string;
  cwd?: string;
  permissionMode?: PermissionMode;
  createdAt: Date;
  messages: Message[];
}

export interface CustomAgent {
  id: string;
  name: string;
  description?: string;
  systemPrompt: string;
  icon?: string;
  color?: string;
  permissionMode?: PermissionMode;
  createdAt: Date;
  updatedAt: Date;
}

// Agent 是 CustomAgent 的别名
export type Agent = CustomAgent;

export type Theme = 'light' | 'dark';

/**
 * 权限请求 - 用于工具调用确认
 */
export interface PermissionRequest {
  requestId: string;
  toolUseId: string;
  toolName: string;
  input: Record<string, unknown>;
  sessionId: string;
  timestamp: number;
}

/**
 * 权限响应
 */
export interface PermissionResponse {
  requestId: string;
  behavior: 'allow' | 'deny';
  message?: string;
}

/**
 * 定时报告
 */
export type ScheduleType = 'cron' | 'every' | 'once';

export interface ScheduledReport {
  id: string;
  name: string;
  prompt: string;
  schedule_type: ScheduleType;
  schedule_value: string;
  timezone: string;
  model: string;
  qq_target_type: 'group' | 'user';
  qq_target_id: string | null;
  active: number;
  last_run_at: string | null;
  last_status: string | null;
  last_result: string | null;
  next_run_at: string | null;
  created_at: string;
  updated_at: string;
  recentRuns?: ReportRun[];
}

export interface ReportRun {
  id: string;
  report_id: string;
  status: string;
  content: string | null;
  error: string | null;
  started_at: string;
  finished_at: string | null;
}

/**
 * 报告表单数据
 */
export interface ReportFormData {
  name: string;
  prompt: string;
  schedule_type: ScheduleType;
  schedule_value: string;
  timezone: string;
  model: string;
  qq_target_type: 'group' | 'user';
  qq_target_id: string;
}

/**
 * QQ Bot 捕获的用户 OpenID
 */
export interface QQOpenId {
  id: number;
  openid: string;
  source: string;
  nickname: string | null;
  first_seen_at: string;
  last_seen_at: string;
}

/**
 * 本地报告文件
 */
export interface ReportFile {
  name: string;
  path: string;
  size: number;
  mtime: string;
}
