import { useState, useCallback } from 'react';
import { v4 as uuidv4 } from 'uuid';
import { Message, ToolCall, PermissionRequest, PermissionMode, Session, CustomAgent, ContentBlock, ExecutionPhase } from '../types';

const STORAGE_KEYS = {
  draftInput: 'draftInput',
};

interface UseChatOptions {
  currentSession: Session | undefined;
  currentSessionId: string | null;
  selectedModel: string;
  getAgent: (id: string) => CustomAgent | undefined;
  addSession: (session: Session) => void;
  updateSession: (sessionId: string, updates: Partial<Session>) => void;
  updateSessionMessages: (sessionId: string, updater: (messages: Message[]) => Message[]) => void;
  updateSessionModel: (sessionId: string, modelId: string) => void;
  setCurrentSessionId: (id: string | null) => void;
  setSessions: React.Dispatch<React.SetStateAction<Session[]>>;
}

interface NewChatOptions {
  agentId: string;
  cwd: string;
  permissionMode: PermissionMode;
  analysisType?: string;  // 分析类型：'stock' | 'stock-screen' | 'market_overview'
  forceNewSession?: boolean; // 强制创建新会话（快捷卡片点击时使用）
}

export function useChat(options: UseChatOptions) {
  const {
    currentSession,
    currentSessionId,
    selectedModel,
    getAgent,
    updateSessionModel,
    setCurrentSessionId,
    setSessions,
  } = options;

  const [isLoading, setIsLoading] = useState(false);
  const [inputValue, setInputValue] = useState(() => {
    return localStorage.getItem(STORAGE_KEYS.draftInput) || '';
  });
  const [permissionRequest, setPermissionRequest] = useState<PermissionRequest | null>(null);

  // 保存输入框内容到 localStorage（防抖）
  const saveInput = useCallback((value: string) => {
    setInputValue(value);
  }, []);

  // 发送消息
  const sendMessage = useCallback(async (
    messageContent: string,
    newChatOptions?: NewChatOptions,
    onNavigate?: (path: string) => void
  ) => {
    console.log('[useChat] sendMessage called, content:', messageContent.slice(0, 50), 'isLoading:', isLoading);
    if (!messageContent.trim() || isLoading) {
      console.log('[useChat] sendMessage blocked, isLoading:', isLoading, 'content empty:', !messageContent.trim());
      return;
    }

    let sessionId = currentSessionId;
    let currentCwd = currentSession?.cwd;
    let currentAgentId = currentSession?.agentId || 'default';
    let currentPermissionMode = currentSession?.permissionMode || 'default';
    
    // 创建新会话的条件：
    // 1. 没有当前会话（!sessionId）且有 newChatOptions
    // 2. newChatOptions 带有 forceNewSession 标志（快捷卡片点击）
    const shouldCreateNewSession = (!sessionId && !!newChatOptions) || !!newChatOptions?.forceNewSession;
    
    if (shouldCreateNewSession && newChatOptions) {
      const selectedAgent = getAgent(newChatOptions.agentId);
      const agentPermissionMode = selectedAgent?.permissionMode || 'default';
      const finalPermissionMode = newChatOptions.permissionMode !== 'default' 
        ? newChatOptions.permissionMode 
        : agentPermissionMode;
      
      const newSession: Session = {
        id: uuidv4(),
        title: messageContent.slice(0, 30) + (messageContent.length > 30 ? '...' : ''),
        model: selectedModel,
        agentId: newChatOptions.agentId,
        cwd: newChatOptions.cwd || undefined,
        permissionMode: finalPermissionMode,
        createdAt: new Date(),
        messages: []
      };
      
      setSessions(prev => [newSession, ...prev]);
      setCurrentSessionId(newSession.id);
      sessionId = newSession.id;
      currentCwd = newSession.cwd;
      currentAgentId = newSession.agentId || 'default';
      currentPermissionMode = newSession.permissionMode || 'default';
      
      updateSessionModel(newSession.id, selectedModel);
      
      onNavigate?.(`/chat/${newSession.id}`);
    }

    const tempUserMessageId = uuidv4();
    const tempAssistantMessageId = uuidv4();

    const userMessage: Message = {
      id: tempUserMessageId,
      role: 'user',
      content: messageContent,
      timestamp: new Date()
    };

    const assistantMessage: Message = {
      id: tempAssistantMessageId,
      role: 'assistant',
      content: '',
      model: selectedModel,
      timestamp: new Date(),
      isStreaming: true,
      contentBlocks: []
    };

    setSessions(prev => prev.map(s => {
      if (s.id === sessionId) {
        const newTitle = s.messages.length === 0 
          ? messageContent.slice(0, 30) + (messageContent.length > 30 ? '...' : '')
          : s.title;
        return {
          ...s,
          title: newTitle,
          messages: [...s.messages, userMessage, assistantMessage]
        };
      }
      return s;
    }));

    setInputValue('');
    localStorage.removeItem(STORAGE_KEYS.draftInput);
    setIsLoading(true);

    const agent = getAgent(currentAgentId);
    const systemPrompt = agent?.systemPrompt;
    const analysisType = newChatOptions?.analysisType;  // 分析类型

    // 使用 AbortController 设置请求超时（5分钟）
    const abortController = new AbortController();
    const timeoutId = setTimeout(() => abortController.abort(), 5 * 60 * 1000);
    
    // isLoading 安全超时：防止异常情况下 loading 状态卡死（6分钟）
    const loadingSafetyId = setTimeout(() => {
      console.warn('[useChat] isLoading stuck, force resetting');
      setIsLoading(false);
    }, 6 * 60 * 1000);

    try {
      // 开发环境直连后端（绕过 Vite 代理，Vite 代理会阻断裂 SSE 流式响应）
      // Vite 编译时 import.meta.env.DEV 会被替换为 true/false
      const apiBase = import.meta.env.DEV ? 'http://localhost:8080' : '';
      const fetchUrl = `${apiBase}/api/chat`;
      console.log('[useChat] Fetching:', fetchUrl, 'DEV:', import.meta.env.DEV);
      const response = await fetch(fetchUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          sessionId,
          message: messageContent,
          model: selectedModel,
          systemPrompt,
          cwd: currentCwd,
          permissionMode: currentPermissionMode,
          analysisType: analysisType || undefined,  // 传递分析类型给后端
        }),
        signal: abortController.signal,
        credentials: 'include',  // 允许跨域携带凭证
        mode: 'cors',            // 显式声明 CORS 模式
      });

      console.log('[useChat] Response status:', response.status, 'ok:', response.ok, 'hasBody:', !!response.body);
      const reader = response.body?.getReader();
      if (!reader) {
        console.error('[useChat] No response body reader!');
      }
      const decoder = new TextDecoder();
      let fullContent = '';
      let usedModel = selectedModel;
      let currentToolCalls: ToolCall[] = [];
      let contentBlocks: ContentBlock[] = [];
      let currentTextBlock: string = '';  // 当前正在积累的文本块
      let realSessionId: string = sessionId!;
      let realAssistantMessageId = tempAssistantMessageId;

      if (reader) {
        console.log('[useChat] Reader obtained, starting to read stream...');
        let lineBuffer = ''; // 缓冲跨 chunk 的不完整行
        let chunkCount = 0;
        while (true) {
          const { done, value } = await reader.read();
          if (done) {
            console.log('[useChat] Stream done, total chunks:', chunkCount, 'total content length:', fullContent.length);
            break;
          }
          chunkCount++;

          const chunk = decoder.decode(value, { stream: true });
          // 将上一次剩余的不完整行拼接到当前 chunk 开头
          const fullChunk = lineBuffer + chunk;
          const lines = fullChunk.split('\n');
          // 最后一行可能不完整，保留到下一次
          lineBuffer = lines.pop() || '';

          for (const line of lines) {
            // Spring SseEmitter 格式为 "data:{json}"（冒号后无空格）
            if (line.startsWith('data:')) {
              try {
                const data = JSON.parse(line.slice(5).trim());
                if (chunkCount <= 3) {
                  console.log('[useChat] SSE event type:', data.type);
                }
                
                if (data.type === 'init') {
                  realSessionId = data.sessionId;
                  realAssistantMessageId = data.assistantMessageId;
                  usedModel = data.model;
                  
                  if (realSessionId !== sessionId) {
                    setSessions(prev => prev.map(s => 
                      s.id === sessionId ? { ...s, id: realSessionId } : s
                    ));
                    setCurrentSessionId(realSessionId);
                    sessionId = realSessionId;
                  }
                  
                  setSessions(prev => prev.map(s => {
                    if (s.id === realSessionId) {
                      return {
                        ...s,
                        messages: s.messages.map(m => 
                          m.id === tempAssistantMessageId 
                            ? { ...m, id: realAssistantMessageId }
                            : m
                        )
                      };
                    }
                    return s;
                  }));
                } else if (data.type === 'status') {
                  // 后端发来的处理进度状态
                  const statusText: string = data.message || data.status || '';
                  console.log('[SSE] status event received:', statusText);
                  setSessions(prev => prev.map(s => {
                    if (s.id === realSessionId) {
                      return {
                        ...s,
                        messages: s.messages.map(m => 
                          m.id === realAssistantMessageId 
                            ? { ...m, statusText }
                            : m
                        )
                      };
                    }
                    return s;
                  }));
                } else if (data.type === 'thinking') {
                  // AI 思考过程 — 创建或更新最后一个 thinking 块（不可变更新）
                  const thinkingContent: string = data.content || '';
                  
                  const lastBlock = contentBlocks[contentBlocks.length - 1];
                  if (lastBlock && lastBlock.type === 'thinking') {
                    contentBlocks = [...contentBlocks.slice(0, -1), { type: 'thinking', content: lastBlock.content + thinkingContent }];
                  } else {
                    // 结束当前文本块，新建 thinking 块
                    currentTextBlock = '';
                    contentBlocks = [...contentBlocks, { type: 'thinking', content: thinkingContent }];
                  }
                  
                  setSessions(prev => prev.map(s => {
                    if (s.id === realSessionId) {
                      return {
                        ...s,
                        messages: s.messages.map(m => 
                          m.id === realAssistantMessageId 
                            ? { ...m, contentBlocks: [...contentBlocks] }
                            : m
                        )
                      };
                    }
                    return s;
                  }));
                } else if (data.type === 'text') {
                  fullContent += data.content;
                  currentTextBlock += data.content;
                  
                  // 更新或创建最后一个文本块（不可变更新）
                  const lastBlock = contentBlocks[contentBlocks.length - 1];
                  if (lastBlock && lastBlock.type === 'text') {
                    contentBlocks = [...contentBlocks.slice(0, -1), { type: 'text', text: currentTextBlock }];
                  } else if (currentTextBlock) {
                    contentBlocks = [...contentBlocks, { type: 'text', text: currentTextBlock }];
                  }
                  
                  setSessions(prev => prev.map(s => {
                    if (s.id === realSessionId) {
                      return {
                        ...s,
                        messages: s.messages.map(m => 
                          m.id === realAssistantMessageId 
                            ? { ...m, content: fullContent, model: usedModel, toolCalls: [...currentToolCalls], contentBlocks: [...contentBlocks] }
                            : m
                        )
                      };
                    }
                    return s;
                  }));
                } else if (data.type === 'tool') {
                  // 如果有累积的文本，先结束当前文本块
                  currentTextBlock = '';
                  
                  const toolCall: ToolCall = {
                    id: data.id || uuidv4(),
                    name: data.name,
                    input: data.input,
                    status: 'running'
                  };
                  // 不可变更新
                  currentToolCalls = [...currentToolCalls, toolCall];
                  contentBlocks = [...contentBlocks, { type: 'tool_use', toolCall }];
                  
                  setSessions(prev => prev.map(s => {
                    if (s.id === realSessionId) {
                      return {
                        ...s,
                        messages: s.messages.map(m => 
                          m.id === realAssistantMessageId 
                            ? { ...m, toolCalls: [...currentToolCalls], contentBlocks: [...contentBlocks] }
                            : m
                        )
                      };
                    }
                    return s;
                  }));
                } else if (data.type === 'tool_result') {
                  // 后端 CLI 返回 tool_use_id，前端使用 toolId
                  const toolId = data.toolId || data.tool_use_id;
                  const toolIndex = toolId 
                    ? currentToolCalls.findIndex(t => t.id === toolId)
                    : currentToolCalls.length - 1;
                  
                  if (toolIndex >= 0) {
                    // 提取结果内容（CLI 返回的 content 可能是数组）
                    const rawContent = data.content;
                    let resultStr: string;
                    if (Array.isArray(rawContent)) {
                      resultStr = rawContent
                        .map((c: any) => (typeof c === 'object' && c.text) ? c.text : JSON.stringify(c))
                        .join('\n');
                    } else if (typeof rawContent === 'string') {
                      resultStr = rawContent;
                    } else {
                      resultStr = JSON.stringify(rawContent);
                    }
                    
                    // 不可变更新 toolCall
                    const updatedToolCall: ToolCall = {
                      ...currentToolCalls[toolIndex],
                      status: data.isError || data.is_error ? 'error' : 'completed',
                      isError: data.isError || data.is_error || false,
                      result: resultStr,
                    };
                    currentToolCalls = [
                      ...currentToolCalls.slice(0, toolIndex),
                      updatedToolCall,
                      ...currentToolCalls.slice(toolIndex + 1),
                    ];
                    
                    // 同步更新 contentBlocks 中对应的工具调用
                    const blockIndex = contentBlocks.findIndex(
                      b => b.type === 'tool_use' && b.toolCall.id === updatedToolCall.id
                    );
                    if (blockIndex >= 0) {
                      contentBlocks = [
                        ...contentBlocks.slice(0, blockIndex),
                        { type: 'tool_use' as const, toolCall: updatedToolCall },
                        ...contentBlocks.slice(blockIndex + 1),
                      ];
                    }
                    
                    setSessions(prev => prev.map(s => {
                      if (s.id === realSessionId) {
                        return {
                          ...s,
                          messages: s.messages.map(m => 
                            m.id === realAssistantMessageId 
                              ? { ...m, toolCalls: [...currentToolCalls], contentBlocks: [...contentBlocks] }
                              : m
                          )
                        };
                      }
                      return s;
                    }));
                  }
                } else if (data.type === 'done') {
                  setSessions(prev => prev.map(s => {
                    if (s.id === realSessionId) {
                      return {
                        ...s,
                        messages: s.messages.map(m => 
                          m.id === realAssistantMessageId 
                            ? { ...m, isStreaming: false }
                            : m
                        )
                      };
                    }
                    return s;
                  }));
                } else if (data.type === 'permission_request') {
                  console.log('[Permission] Request received:', data);
                  setPermissionRequest({
                    requestId: data.requestId,
                    toolUseId: data.toolUseId,
                    toolName: data.toolName,
                    input: data.input,
                    sessionId: data.sessionId,
                    timestamp: data.timestamp
                  });
                }
              } catch {
                // 忽略解析错误
              }
            }
          }
        }
      }
    } catch (error: any) {
      console.error('[useChat] Error caught:', error?.name, error?.message, error);
      const errorMsg = error?.name === 'AbortError' 
        ? '请求超时，请稍后重试' 
        : '发生错误，请重试';
      setSessions(prev => prev.map(s => {
        if (s.id === sessionId) {
          return {
            ...s,
            messages: s.messages.map(m => 
              m.id === tempAssistantMessageId 
                ? { ...m, content: errorMsg, isStreaming: false }
                : m
            )
          };
        }
        return s;
      }));
    } finally {
      clearTimeout(timeoutId);
      clearTimeout(loadingSafetyId);
      setIsLoading(false);
    }
  }, [currentSession, currentSessionId, selectedModel, getAgent, updateSessionModel, setCurrentSessionId, setSessions, isLoading]);

  // 处理停止事件
  const handleStop = useCallback(() => {
    console.log('ChatSender stop event');
    setIsLoading(false);
  }, []);

  // 处理权限允许
  const handlePermissionAllow = useCallback(async () => {
    if (!permissionRequest) return;
    
    console.log('[Permission] User allowed:', permissionRequest.requestId);
    
    await fetch('/api/permission-response', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        requestId: permissionRequest.requestId,
        behavior: 'allow'
      })
    });
    
    setPermissionRequest(null);
  }, [permissionRequest]);

  // 处理权限拒绝
  const handlePermissionDeny = useCallback(async () => {
    if (!permissionRequest) return;
    
    console.log('[Permission] User denied:', permissionRequest.requestId);
    
    await fetch('/api/permission-response', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        requestId: permissionRequest.requestId,
        behavior: 'deny',
        message: '用户拒绝了此操作'
      })
    });
    
    setPermissionRequest(null);
  }, [permissionRequest]);

  return {
    isLoading,
    inputValue,
    setInputValue: saveInput,
    permissionRequest,
    sendMessage,
    handleStop,
    handlePermissionAllow,
    handlePermissionDeny,
  };
}
