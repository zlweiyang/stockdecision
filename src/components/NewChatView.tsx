import { Input, Button, Tag } from 'tdesign-react';
import { FolderOpenIcon } from 'tdesign-icons-react';
import { TrendingUp, TrendingDown, Minus, Zap, LineChart, BarChart3, Search, Bot } from 'lucide-react';
import { APP_CONFIG } from '../config';
import { Model, Agent, PermissionMode } from '../types';
import { ICON_MAP } from '../utils/iconMap';

interface NewChatViewProps {
  agents: Agent[];
  models: Model[];
  selectedModel: string;
  newChatAgentId: string;
  newChatCwd: string;
  newChatPermissionMode: PermissionMode;
  onSelectModel: (modelId: string) => void;
  onSelectAgent: (agentId: string) => void;
  onSetCwd: (cwd: string) => void;
  onSetPermissionMode: (mode: PermissionMode) => void;
  onFillInput: (text: string) => void;  // 填充输入框
}

// 主要操作入口 — 直接生成买卖建议
const PRIMARY_ACTIONS = [
  {
    icon: TrendingUp,
    title: '今天该买什么ETF？',
    description: '基于技术面+资金面+估值，生成今日买入建议清单',
    text: '基于当前市场实时数据，从技术面（MACD/RSI/均线）、资金面（北向资金/主力净流入）、估值（PE历史分位）三个维度综合分析，直接给出今天值得买入的3-5个行业ETF，每个给出具体买入逻辑、建议仓位和止损位。',
    color: '#e34d59',
    tag: '买入建议',
    tagColor: 'error',
  },
  {
    icon: TrendingDown,
    title: '今天该卖什么ETF？',
    description: '提示技术走弱+资金流出的ETF，生成卖出/减仓建议',
    text: '基于当前市场实时数据，分析哪些行业ETF出现MACD死叉/RSI超买回落/主力资金持续流出/估值过高信号，直接给出建议卖出或减仓的3-5个ETF，每个说明卖出逻辑和风险级别。',
    color: '#00a870',
    tag: '卖出建议',
    tagColor: 'success',
  },
];

// 深度分析入口
const ANALYSIS_ACTIONS = [
  {
    icon: BarChart3,
    title: '多行业对比',
    text: '对比当前半导体、新能源、消费、医药、金融五大行业ETF的技术面强弱、资金态度和估值水平，给出相对排序和配置建议。',
    color: '#0052d9',
  },
  {
    icon: LineChart,
    title: '持仓诊断',
    text: '假设我持有[光伏ETF 20% + 白酒ETF 20% + 券商ETF 20%]，请对每个持仓进行技术面+资金面分析，给出调仓建议（加仓/持有/减仓/清仓）。',
    color: '#0594fa',
  },
  {
    icon: Zap,
    title: '资金面追踪',
    text: '今日北向资金、主力资金、融资融券数据中，哪些行业ETF获得最多资金流入？哪些在持续流出？据此给出资金面视角的买入/卖出建议。',
    color: '#ed7b2f',
  },
  {
    icon: Search,
    title: '单ETF深度分析',
    text: '对半导体ETF进行完整的多维度分析：技术面（MACD/RSI/布林带/均线/K线形态）、资金面（北向/主力/ETF份额/融资）、基本面（PE分位/景气度），直接给出✅买入/❌卖出/⏸️观望结论。',
    color: '#834ec2',
  },
];

export function NewChatView({
  agents,
  newChatAgentId,
  newChatCwd,
  onSelectAgent,
  onSetCwd,
  onSetPermissionMode,
  onFillInput,
}: NewChatViewProps) {
  const selectedAgent = agents.find(a => a.id === newChatAgentId);

  return (
    <div className="flex flex-col items-center justify-center min-h-full py-6">
      <div className="w-full max-w-[700px]">
        {/* Logo 和标题 */}
        <div className="text-center mb-6">
          <div 
            className="w-16 h-16 rounded-2xl flex items-center justify-center mb-3 shadow-lg mx-auto"
            style={{ 
              background: 'linear-gradient(135deg, #e34d59, #ed7b2f)'
            }}
          >
            <TrendingUp size={28} color="white" />
          </div>
          <h2 
            className="text-xl font-bold mb-1"
            style={{ color: 'var(--td-text-color-primary)' }}
          >
            {APP_CONFIG.name}
          </h2>
          <p style={{ color: 'var(--td-text-color-secondary)', fontSize: '13px' }}>
            基于技术面+资金面数据，直接给出明确的ETF买卖决策建议
          </p>
        </div>
        
        {/* 核心操作区：买入 / 卖出建议 */}
        <div className="mb-6">
          <div className="flex items-center gap-2 mb-3">
            <Zap size={14} color="#e34d59" />
            <span className="text-xs font-semibold" style={{ color: 'var(--td-text-color-secondary)' }}>
              核心决策
            </span>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {PRIMARY_ACTIONS.map((item, idx) => (
              <PrimaryActionCard
                key={idx}
                icon={item.icon}
                title={item.title}
                description={item.description}
                text={item.text}
                color={item.color}
                tag={item.tag}
                tagColor={item.tagColor as 'error' | 'success'}
                onFillInput={onFillInput}
              />
            ))}
          </div>
        </div>

        {/* 深度分析区 */}
        <div className="mb-6">
          <div className="flex items-center gap-2 mb-3">
            <LineChart size={14} color="#0052d9" />
            <span className="text-xs font-semibold" style={{ color: 'var(--td-text-color-secondary)' }}>
              深度分析
            </span>
          </div>
          <div className="grid grid-cols-2 gap-2">
            {ANALYSIS_ACTIONS.map((item, idx) => (
              <QuickSuggestionCard
                key={idx}
                icon={item.icon}
                title={item.title}
                text={item.text}
                color={item.color}
                onFillInput={onFillInput}
              />
            ))}
          </div>
        </div>

        {/* Agent 选择（可折叠） */}
        <details className="mb-4 group">
          <summary className="cursor-pointer text-xs font-medium flex items-center gap-2" style={{ color: 'var(--td-text-color-placeholder)' }}>
            <Bot size={12} />
            高级选项 — 自定义 Agent 和工作目录
          </summary>
          <div className="mt-3 space-y-3">
            {/* Agent 选择 */}
            <div>
              <label className="block text-xs font-medium mb-1.5" style={{ color: 'var(--td-text-color-primary)' }}>
                选择 Agent
              </label>
              <div className="grid grid-cols-3 gap-1.5 max-h-[160px] overflow-y-auto">
                {agents.map(agent => {
                  const AgentIcon = ICON_MAP[agent.icon || 'Bot'] || Bot;
                  const isSelected = agent.id === newChatAgentId;
                  return (
                    <div
                      key={agent.id}
                      className="p-2 rounded-lg cursor-pointer transition-all border"
                      style={{
                        borderColor: isSelected ? (agent.color || 'var(--td-brand-color)') : 'var(--td-component-border)',
                        backgroundColor: isSelected ? 'var(--td-brand-color-light)' : 'var(--td-bg-color-component)',
                      }}
                      onClick={() => {
                        onSelectAgent(agent.id);
                        if (agent.permissionMode) {
                          onSetPermissionMode(agent.permissionMode);
                        }
                      }}
                    >
                      <div className="flex items-center gap-1.5">
                        <div 
                          className="w-6 h-6 rounded flex items-center justify-center flex-shrink-0"
                          style={{ backgroundColor: agent.color || '#0052d9' }}
                        >
                          <AgentIcon size={12} color="white" />
                        </div>
                        <div className="text-[11px] font-medium truncate" style={{ color: 'var(--td-text-color-primary)' }}>
                          {agent.name}
                        </div>
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>

            {/* 工作目录 */}
            <div>
              <label className="block text-xs font-medium mb-1.5" style={{ color: 'var(--td-text-color-primary)' }}>
                工作目录 <span style={{ color: 'var(--td-text-color-placeholder)' }}>(可选)</span>
              </label>
              <Input
                size="small"
                value={newChatCwd}
                onChange={(v) => onSetCwd(v as string)}
                placeholder="/Users/username/projects/my-app"
                prefixIcon={<FolderOpenIcon />}
              />
            </div>
          </div>
        </details>
        
        {/* 提示文字 */}
        <p className="text-center text-[11px]" style={{ color: 'var(--td-text-color-placeholder)' }}>
          模型和权限模式可在输入框下方切换
        </p>
      </div>
    </div>
  );
}

// 核心操作卡片 — 买入/卖出入口
function PrimaryActionCard({
  icon: Icon,
  title,
  description,
  text,
  color,
  tag,
  tagColor,
  onFillInput,
}: {
  icon: React.ComponentType<{ size?: number | string; color?: string; stroke?: string }>;
  title: string;
  description: string;
  text: string;
  color: string;
  tag: string;
  tagColor: 'error' | 'success';
  onFillInput: (text: string) => void;
}) {
  const handleClick = () => {
    onFillInput(text);
  };

  return (
    <div
      className="p-4 rounded-xl cursor-pointer transition-all duration-200 border hover:shadow-md"
      style={{
        borderColor: color + '30',
        backgroundColor: `var(--td-bg-color-container)`,
      }}
      onClick={handleClick}
    >
      <div className="flex items-start gap-3">
        <div 
          className="w-10 h-10 rounded-xl flex items-center justify-center flex-shrink-0 mt-0.5"
          style={{ backgroundColor: color + '15' }}
        >
          <Icon size={20} color={color} />
        </div>
        <div className="flex-1 min-w-0">
          <div className="flex items-center gap-2 mb-1">
            <span className="text-sm font-semibold" style={{ color: 'var(--td-text-color-primary)' }}>
              {title}
            </span>
            <Tag size="small" theme={tagColor} variant="light">
              {tag}
            </Tag>
          </div>
          <p className="text-xs leading-relaxed" style={{ color: 'var(--td-text-color-secondary)' }}>
            {description}
          </p>
        </div>
      </div>
    </div>
  );
}

// 快捷分析卡片组件
function QuickSuggestionCard({
  icon: Icon,
  title,
  text,
  color,
  onFillInput,
}: {
  icon: React.ComponentType<{ size?: number | string; color?: string; stroke?: string }>;
  title: string;
  text: string;
  color: string;
  onFillInput: (text: string) => void;
}) {
  const handleClick = () => {
    onFillInput(text);
  };

  return (
    <Button
      variant="outline"
      block
      className="!justify-start !h-auto !py-3 !px-3"
      onClick={handleClick}
    >
      <div className="flex items-center gap-2.5 w-full">
        <div 
          className="w-8 h-8 rounded-lg flex items-center justify-center flex-shrink-0"
          style={{ backgroundColor: color + '15' }}
        >
          <Icon size={15} color={color} />
        </div>
        <div className="flex-1 min-w-0 text-left">
          <div className="text-xs font-medium" style={{ color: 'var(--td-text-color-primary)' }}>
            {title}
          </div>
          <div className="text-[11px] truncate mt-0.5 leading-tight" style={{ color: 'var(--td-text-color-placeholder)' }}>
            {text.slice(0, 40)}...
          </div>
        </div>
      </div>
    </Button>
  );
}
