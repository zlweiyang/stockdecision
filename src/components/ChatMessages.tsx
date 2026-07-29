import { useState, useEffect, useRef } from 'react';
import { Loading } from 'tdesign-react';
import { ChatMarkdown } from '@tdesign-react/chat';
import { User, Bot, Brain, ChevronDown, ChevronUp } from 'lucide-react';
import { Message, Model, PermissionRequest, ContentBlock } from '../types';
import { ToolCallsCollapse } from './ToolCallsCollapse';
import { InlinePermissionCard } from './InlinePermissionCard';

interface ChatMessagesProps {
  messages: Message[];
  models: Model[];
  messagesEndRef: React.RefObject<HTMLDivElement>;
  // 内联权限确认相关
  permissionRequest?: PermissionRequest | null;
  onPermissionAllow?: () => void;
  onPermissionDeny?: () => void;
}

export function ChatMessages({ 
  messages, 
  models, 
  messagesEndRef,
  permissionRequest,
  onPermissionAllow,
  onPermissionDeny
}: ChatMessagesProps) {
  const formatModelName = (modelId: string) => {
    const model = models.find(m => m.modelId === modelId);
    const name = model?.name || modelId;
    return name
      .replace(/^(Claude|GPT|Gemini|Kimi|DeepSeek|Qwen|GLM)\s*/i, '')
      .replace(/-/g, ' ')
      .trim() || name;
  };

  // 渲染单个内容块
  const renderContentBlock = (block: ContentBlock, index: number, isStreaming?: boolean, isLast?: boolean) => {
    if (block.type === 'text') {
      return (
        <div 
          key={`text-${index}`}
          className="px-4 py-3 leading-relaxed break-words"
          style={{
            backgroundColor: 'var(--td-bg-color-component)',
            color: 'var(--td-text-color-primary)',
            borderRadius: '16px 16px 16px 4px'
          }}
        >
          <div className="chat-markdown">
            <ChatMarkdown content={block.text} />
          </div>
          {isStreaming && isLast && (
            <span 
              className="animate-cursor-blink ml-0.5"
              style={{ color: 'var(--td-brand-color)' }}
            >
              |
            </span>
          )}
        </div>
      );
    } else if (block.type === 'thinking') {
      return (
        <ThinkingBlock
          key={`thinking-${index}`}
          content={block.content}
          isStreaming={isStreaming || false}
        />
      );
    } else if (block.type === 'tool_use') {
      return (
        <ToolCallsCollapse
          key={`tool-${block.toolCall.id}`}
          toolCalls={[block.toolCall]}
          isStreaming={isStreaming && block.toolCall.status === 'running'}
        />
      );
    }
    return null;
  };

  // 判断块所属阶段并渲染分隔标签
  const renderAssistantContent = (message: Message) => {
    // 优先使用 contentBlocks（按顺序排列）
    if (message.contentBlocks && message.contentBlocks.length > 0) {
      const blocks = message.contentBlocks;
      const elements: React.ReactNode[] = [];
      
      let currentPhase: string = '';
      
      for (let i = 0; i < blocks.length; i++) {
        const block = blocks[i];
        const prevBlock = i > 0 ? blocks[i - 1] : null;
        
        // 检测阶段变化
        let newPhase = '';
        if (block.type === 'thinking') {
          newPhase = 'thinking';
        } else if (block.type === 'tool_use') {
          newPhase = 'executing';
        } else if (block.type === 'text') {
          newPhase = 'reporting';
        }
        
        // 阶段切换时插入分隔标签
        if (newPhase !== currentPhase && newPhase !== '') {
          // 判断是否是阶段切换
          const isPhaseChange = currentPhase !== '' && currentPhase !== newPhase;
          currentPhase = newPhase;
          
          if (isPhaseChange || (i === 0 && newPhase === 'thinking')) {
            elements.push(
              <PhaseLabel key={`phase-${i}`} phase={newPhase} />
            );
          }
        }
        
        elements.push(
          renderContentBlock(block, i, message.isStreaming, i === blocks.length - 1)
        );
      }
      
      return elements;
    }
    
    // 兼容旧数据：先显示所有工具调用，再显示文本
    return (
      <>
        {message.toolCalls && message.toolCalls.length > 0 && (
          <ToolCallsCollapse
            toolCalls={message.toolCalls}
            isStreaming={message.isStreaming}
          />
        )}
        {message.content && (
          <div 
            className="px-4 py-3 leading-relaxed break-words"
            style={{
              backgroundColor: 'var(--td-bg-color-component)',
              color: 'var(--td-text-color-primary)',
              borderRadius: '16px 16px 16px 4px'
            }}
          >
            <div className="chat-markdown">
              <ChatMarkdown content={message.content} />
            </div>
            {message.isStreaming && (
              <span 
                className="animate-cursor-blink ml-0.5"
                style={{ color: 'var(--td-brand-color)' }}
              >
                |
              </span>
            )}
          </div>
        )}
      </>
    );
  };

  return (
    <div className="flex flex-col gap-6 max-w-3xl mx-auto">
      {messages.map(message => (
        <div 
          key={message.id} 
          className={`flex gap-3 ${message.role === 'user' ? 'flex-row-reverse' : ''}`}
        >
          <div 
            className="w-9 h-9 flex items-center justify-center flex-shrink-0 rounded-full self-start"
            style={{
              backgroundColor: message.role === 'user' 
                ? 'var(--td-brand-color)' 
                : 'var(--td-bg-color-component)',
              color: message.role === 'user' 
                ? 'white' 
                : 'var(--td-text-color-primary)'
            }}
          >
            {message.role === 'user' ? <User size={18} /> : <Bot size={18} />}
          </div>
          <div 
            className={`flex flex-col gap-2 max-w-[80%] ${message.role === 'user' ? 'items-end' : ''}`}
          >
            {message.role === 'assistant' && message.model && (
              <span 
                className="text-xs"
                style={{ color: 'var(--td-text-color-placeholder)' }}
              >
                {formatModelName(message.model)}
              </span>
            )}
            
            {/* 用户消息 */}
            {message.role === 'user' && (
              <div 
                className="px-4 py-3 leading-relaxed break-words"
                style={{
                  backgroundColor: 'var(--td-brand-color)',
                  color: 'white',
                  borderRadius: '16px 16px 4px 16px'
                }}
              >
                {message.content}
              </div>
            )}
            
            {/* 助手消息 - 按顺序渲染内容块 */}
            {message.role === 'assistant' && renderAssistantContent(message)}
            
            {/* 思考中状态（没有任何内容时显示） */}
            {message.role === 'assistant' && message.isStreaming && 
             !message.content && 
             (!message.contentBlocks || message.contentBlocks.length === 0) && 
             (!message.toolCalls || message.toolCalls.length === 0) && (
              <div 
                className="flex items-center gap-3 px-4 py-3 rounded-lg"
                style={{ backgroundColor: 'var(--td-bg-color-component)' }}
              >
                <Loading size="small" />
                <div className="flex flex-col gap-1">
                  <span 
                    className="text-sm font-medium"
                    style={{ color: 'var(--td-text-color-primary)' }}
                  >
                    AI 正在分析您的问题...
                  </span>
                  <span 
                    className="text-xs"
                    style={{ color: 'var(--td-text-color-placeholder)' }}
                  >
                    {message.statusText || '正在制定分析计划，请稍候'}
                  </span>
                </div>
              </div>
            )}
          </div>
        </div>
      ))}
      
      {/* 内联权限确认 - 横向简洁展示 */}
      {permissionRequest && onPermissionAllow && onPermissionDeny && (
        <div className="flex gap-3 ml-12">
          <InlinePermissionCard
            request={permissionRequest}
            onAllow={onPermissionAllow}
            onDeny={onPermissionDeny}
          />
        </div>
      )}
      
      <div ref={messagesEndRef} />
    </div>
  );
}

// ========== 子组件 ==========

/**
 * 阶段标签 — 在思考/执行/报告阶段切换时显示
 */
function PhaseLabel({ phase }: { phase: string }) {
  const config: Record<string, { icon: React.ReactNode; label: string; color: string; bgColor: string }> = {
    thinking: {
      icon: <Brain size={14} />,
      label: '分析规划',
      color: '#d97706',
      bgColor: '#fef3c7',
    },
    executing: {
      icon: <ChevronDown size={14} />,
      label: '数据采集',
      color: '#2563eb',
      bgColor: '#dbeafe',
    },
    reporting: {
      icon: <ChevronUp size={14} />,
      label: '分析报告',
      color: '#059669',
      bgColor: '#d1fae5',
    },
  };

  const cfg = config[phase];
  if (!cfg) return null;

  return (
    <div className="flex items-center gap-1.5 px-3 py-1 rounded-full w-fit my-1"
      style={{ backgroundColor: cfg.bgColor }}
    >
      <span style={{ color: cfg.color }}>{cfg.icon}</span>
      <span className="text-xs font-medium" style={{ color: cfg.color }}>
        {cfg.label}
      </span>
    </div>
  );
}

/**
 * 思考块 — 可折叠显示 AI 的思考过程
 */
function ThinkingBlock({ content, isStreaming }: { content: string; isStreaming: boolean }) {
  const [expanded, setExpanded] = useState(true);
  const contentRef = useRef<HTMLDivElement>(null);
  const prevContentLenRef = useRef(0);
  
  // 流式输入时自动滚动到底部
  useEffect(() => {
    if (contentRef.current) {
      contentRef.current.scrollTop = contentRef.current.scrollHeight;
    }
  }, [content.length]);
  
  // 新内容到达时自动展开
  useEffect(() => {
    if (content.length > prevContentLenRef.current) {
      setExpanded(true);
    }
    prevContentLenRef.current = content.length;
  }, [content.length]);
  
  // 截断显示（折叠时只显示前3行）
  const lines = content.split('\n');
  const previewLines = 3;
  const preview = lines.slice(0, previewLines).join('\n');
  const hasMore = lines.length > previewLines;
  const displayContent = expanded ? content : (hasMore ? preview + '\n...' : preview);

  return (
    <div className="rounded-lg overflow-hidden border" 
      style={{ 
        backgroundColor: '#fffbeb', 
        borderColor: '#fcd34d' 
      }}
    >
      {/* 标题栏 */}
      <div 
        className="flex items-center gap-2 px-3 py-2 cursor-pointer select-none"
        style={{ backgroundColor: '#fef3c7' }}
        onClick={() => !isStreaming && setExpanded(!expanded)}
      >
        {isStreaming ? (
          <Loading size="small" />
        ) : (
          <Brain size={14} style={{ color: '#d97706' }} />
        )}
        <span className="text-sm font-medium flex-1" style={{ color: '#92400e' }}>
          {isStreaming ? '正在思考...' : '思考过程'}
        </span>
        {!isStreaming && (
          expanded 
            ? <ChevronUp size={14} style={{ color: '#a16207' }} />
            : <ChevronDown size={14} style={{ color: '#a16207' }} />
        )}
      </div>
      
      {/* 内容区 */}
      <div 
        ref={contentRef}
        className="px-3 py-2 text-sm leading-relaxed whitespace-pre-wrap break-words max-h-60 overflow-y-auto"
        style={{ color: '#78350f' }}
      >
        {displayContent}
        {isStreaming && (
          <span className="animate-cursor-blink ml-0.5" style={{ color: '#d97706' }}>|</span>
        )}
      </div>
    </div>
  );
}
