import { Input, Button, Tag } from 'tdesign-react';
import { FolderOpenIcon } from 'tdesign-icons-react';
import { TrendingUp, TrendingDown, Zap, LineChart, BarChart3, Search, Bot, Target, Flame, Skull, Filter, Sparkles, Globe } from 'lucide-react';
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
  onFillInput: (text: string) => void;
  onSendStockAnalysis: (text: string, analysisType?: AnalysisType) => void;
  onScreenStock: (text: string) => void;
}

type TagTheme = 'default' | 'primary' | 'danger' | 'warning' | 'success';
type AnalysisType = 'stock' | 'stock-screen' | 'market_overview';

// ============ 大盘研判入口（新增）============
const MARKET_OVERVIEW = {
  icon: Globe,
  title: '今日大盘研判',
  description: '快速研判A股整体市场：指数表现、情绪、资金、板块轮动，给出配置建议',
  text: `作为A股市场宏观策略分析师，请基于最新市场数据，快速研判当前A股整体状况：
1. 主要指数表现和涨跌比
2. 两市成交额和北向资金动向
3. 热点板块和最弱板块分析
4. 市场情绪判断（强势/震荡/弱势）
5. 给出明确的仓位和配置方向建议`,
  color: '#0052d9',
  tag: '大盘研判',
  tagColor: 'primary' as TagTheme,
  analysisType: 'market_overview' as const,
};

// ============ ETF 分析入口（改为直接发送，统一交互）============
const PRIMARY_ACTIONS = [
  {
    icon: TrendingUp,
    title: '今天该买什么ETF？',
    description: '基于技术面+资金面+估值，生成今日买入建议清单',
    text: '基于当前市场实时数据，从技术面（MACD/RSI/均线）、资金面（北向资金/主力净流入）、估值（PE历史分位）三个维度综合分析，直接给出今天值得买入的3-5个行业ETF，每个给出具体买入逻辑、建议仓位和止损位。',
    color: '#e34d59',
    tag: '买入建议',
    tagColor: 'danger' as TagTheme,
  },
  {
    icon: TrendingDown,
    title: '今天该卖什么ETF？',
    description: '提示技术走弱+资金流出的ETF，生成卖出/减仓建议',
    text: '基于当前市场实时数据，分析哪些行业ETF出现MACD死叉/RSI超买回落/主力资金持续流出/估值过高信号，直接给出建议卖出或减仓的3-5个ETF，每个说明卖出逻辑和风险级别。',
    color: '#00a870',
    tag: '卖出建议',
    tagColor: 'success' as TagTheme,
  },
];

// ============ 个股分析入口 ============
const STOCK_ACTIONS = [
  {
    icon: Flame,
    title: '未来一周强力推荐买入',
    description: 'AI筛选技术面突破+资金流入+业绩优良的个股，给出目标价和止损位',
    text: `作为A股个股量化分析师，请基于最新市场数据，筛选出未来一周（5个交易日）最值得买入的A股个股。

分析要求：
1. 通过WebSearch获取当前热点板块和强势个股
2. 从技术面（MACD金叉、均线多头排列、放量突破）、资金面（北向资金流入、主力净买入）、基本面（PE合理、业绩增长）三个维度综合打分
3. 选出评分最高的5-8只个股
4. 每只个股给出：现价、目标价、上涨空间、买入逻辑（3个核心理由）、止损位、信心度（1-5星）

严格按照以下格式输出：
## 🔥 未来一周强力推荐买入
| 股票代码 | 股票名称 | 现价 | 目标价 | 上涨空间 | 买入逻辑（核心3点） | 止损位 | 信心度 |
|---------|---------|------|--------|---------|-------------------|--------|--------|`,
    color: '#e34d59',
    tag: '个股买入',
    tagColor: 'danger' as TagTheme,
    analysisType: 'stock' as const,
  },
  {
    icon: Skull,
    title: '未来一周强力建议卖出',
    description: 'AI识别技术走弱+资金出逃+基本面恶化的个股，提示风险',
    text: `作为A股个股量化分析师，请基于最新市场数据，筛选出未来一周（5个交易日）最需要警惕和卖出的A股个股。

分析要求：
1. 通过WebSearch获取近期跌幅居前、资金流出的个股
2. 从技术面（MACD死叉、跌破关键均线、放量下跌）、资金面（北向资金流出、主力净卖出）、基本面（业绩下滑、估值虚高）三个维度综合判断
3. 选出风险最高的5-8只个股
4. 每只个股给出：现价、风险位、下跌风险、卖出逻辑（3个核心理由）、信心度（1-5星）

严格按照以下格式输出：
## 💀 未来一周强力建议卖出
| 股票代码 | 股票名称 | 现价 | 风险位 | 下跌风险 | 卖出逻辑（核心3点） | 信心度 |
|---------|---------|------|--------|---------|-------------------|--------|`,
    color: '#00a870',
    tag: '个股卖出',
    tagColor: 'success' as TagTheme,
    analysisType: 'stock' as const,
  },
];

// ============ 自然语言选股 — 快捷示例 ============
const SCREEN_EXAMPLES = [
  { text: '筛选PE低于20、ROE大于15%、市值超过200亿的消费股' },
  { text: '筛选MACD日线金叉、北向资金连续5日净买入的新能源股' },
  { text: '筛选股息率大于3%、营收增速超过20%的低估值蓝筹股' },
  { text: '筛选近期放量突破60日均线、主力资金持续流入的科技股' },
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
  onSendStockAnalysis,
  onScreenStock,
}: NewChatViewProps) {
  return (
    <div className="flex flex-col items-center justify-center min-h-full py-6">
      <div className="w-full max-w-[760px]">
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
            {APP_CONFIG.description}
          </p>
        </div>

        {/* ========== 🔍 自然语言选股 ========== */}
        <div className="mb-6">
          <div className="flex items-center gap-2 mb-3">
            <Sparkles size={14} color="#7c3aed" />
            <span className="text-xs font-semibold" style={{ color: 'var(--td-text-color-secondary)' }}>
              自然语言选股
            </span>
            <Tag size="small" theme="primary" variant="light">热点</Tag>
          </div>
          {/* 主卡片 */}
          <div
            className="p-5 rounded-xl cursor-pointer transition-all duration-200 border-2 hover:shadow-lg hover:scale-[1.005] mb-3"
            style={{
              borderColor: '#7c3aed40',
              background: 'linear-gradient(135deg, var(--td-bg-color-container), #7c3aed08)',
            }}
            onClick={() => {
              onFillInput('请帮我筛选');
              onScreenStock('');
            }}
          >
            <div className="flex items-start gap-3 mb-3">
              <div 
                className="w-11 h-11 rounded-xl flex items-center justify-center flex-shrink-0"
                style={{ background: 'linear-gradient(135deg, #7c3aed20, #7c3aed35)' }}
              >
                <Filter size={22} color="#7c3aed" />
              </div>
              <div className="flex-1">
                <div className="flex items-center gap-2 mb-1.5">
                  <span className="text-sm font-bold" style={{ color: 'var(--td-text-color-primary)' }}>
                    用一句话描述你想要的股票
                  </span>
                </div>
                <p className="text-xs leading-relaxed mb-3" style={{ color: 'var(--td-text-color-secondary)' }}>
                  支持行业、市值、估值、技术面、资金面等多维度自由组合，AI自动解析条件并筛选
                </p>
                <div className="flex items-center gap-1">
                  <span className="text-[10px] font-medium" style={{ color: '#7c3aed' }}>
                    输入你的条件，按下发送 →
                  </span>
                </div>
              </div>
            </div>
          </div>
          {/* 快捷示例 */}
          <div className="grid grid-cols-2 gap-1.5">
            {SCREEN_EXAMPLES.map((item, idx) => (
              <ScreenExampleChip
                key={idx}
                text={item.text}
                onFillInput={onFillInput}
                onScreenStock={onScreenStock}
              />
            ))}
          </div>
        </div>

        {/* ========== 🌍 大盘研判 ========== */}
        <div className="mb-4">
          <div
            className="p-4 rounded-xl cursor-pointer transition-all duration-200 border-2 hover:shadow-lg hover:scale-[1.002]"
            style={{
              borderColor: `${MARKET_OVERVIEW.color}30`,
              background: `linear-gradient(135deg, var(--td-bg-color-container), ${MARKET_OVERVIEW.color}06)`,
            }}
            onClick={() => onSendStockAnalysis(MARKET_OVERVIEW.text, MARKET_OVERVIEW.analysisType)}
          >
            <div className="flex items-center gap-3">
              <div 
                className="w-10 h-10 rounded-xl flex items-center justify-center flex-shrink-0"
                style={{ background: `linear-gradient(135deg, ${MARKET_OVERVIEW.color}20, ${MARKET_OVERVIEW.color}35)` }}
              >
                <Globe size={20} color={MARKET_OVERVIEW.color} />
              </div>
              <div className="flex-1 min-w-0">
                <div className="font-semibold text-sm" style={{ color: 'var(--td-text-color-primary)' }}>
                  {MARKET_OVERVIEW.title}
                </div>
                <div className="text-[11px] mt-0.5" style={{ color: 'var(--td-text-color-secondary)' }}>
                  {MARKET_OVERVIEW.description}
                </div>
              </div>
              <Tag size="small" theme={MARKET_OVERVIEW.tagColor} variant="light">{MARKET_OVERVIEW.tag}</Tag>
            </div>
          </div>
        </div>

        {/* ========== 🔥 个股分析：强力推荐买入/卖出 ========== */}
        <div className="mb-6">
          <div className="flex items-center gap-2 mb-3">
            <Target size={14} color="#e34d59" />
            <span className="text-xs font-semibold" style={{ color: 'var(--td-text-color-secondary)' }}>
              个股推荐 · 未来一周
            </span>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {STOCK_ACTIONS.map((item, idx) => (
              <StockActionCard
                key={idx}
                icon={item.icon}
                title={item.title}
                description={item.description}
                text={item.text}
                color={item.color}
                tag={item.tag}
                tagColor={item.tagColor}
                onSendStockAnalysis={onSendStockAnalysis}
                analysisType={item.analysisType}
              />
            ))}
          </div>
        </div>

        {/* ========== ETF 核心操作区 ========== */}
        <div className="mb-6">
          <div className="flex items-center gap-2 mb-3">
            <Zap size={14} color="#0052d9" />
            <span className="text-xs font-semibold" style={{ color: 'var(--td-text-color-secondary)' }}>
              ETF 核心决策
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
                tagColor={item.tagColor}
                onSendStockAnalysis={onSendStockAnalysis}
              />
            ))}
          </div>
        </div>

        {/* 深度分析区 */}
        <div className="mb-6">
          <div className="flex items-center gap-2 mb-3">
            <LineChart size={14} color="#0052d9" />
            <span className="text-xs font-semibold" style={{ color: 'var(--td-text-color-secondary)' }}>
              ETF 深度分析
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

// ========== 个股分析专用卡片 ==========
function StockActionCard({
  icon: Icon,
  title,
  description,
  text,
  color,
  tag,
  tagColor,
  onSendStockAnalysis,
  analysisType,
}: {
  icon: React.ComponentType<{ size?: number | string; color?: string }>;
  title: string;
  description: string;
  text: string;
  color: string;
  tag: string;
  tagColor: TagTheme;
  onSendStockAnalysis: (text: string, analysisType: AnalysisType) => void;
  analysisType: AnalysisType;
}) {
  const handleClick = () => {
    onSendStockAnalysis(text, analysisType);
  };

  return (
    <div
      className="p-4 rounded-xl cursor-pointer transition-all duration-200 border hover:shadow-md hover:scale-[1.01]"
      style={{
        borderColor: color + '40',
        backgroundColor: `var(--td-bg-color-container)`,
        borderWidth: '2px',
      }}
      onClick={handleClick}
    >
      <div className="flex items-start gap-3">
        <div 
          className="w-11 h-11 rounded-xl flex items-center justify-center flex-shrink-0 mt-0.5"
          style={{ 
            background: `linear-gradient(135deg, ${color}20, ${color}30)` 
          }}
        >
          <Icon size={22} color={color} />
        </div>
        <div className="flex-1 min-w-0">
          <div className="flex items-center gap-2 mb-1.5">
            <span className="text-sm font-bold" style={{ color: 'var(--td-text-color-primary)' }}>
              {title}
            </span>
            <Tag size="small" theme={tagColor} variant="light">
              {tag}
            </Tag>
          </div>
          <p className="text-xs leading-relaxed" style={{ color: 'var(--td-text-color-secondary)' }}>
            {description}
          </p>
          <div className="mt-2 flex items-center gap-1">
            <span className="text-[10px]" style={{ color: 'var(--td-brand-color)' }}>
              点击立即分析 →
            </span>
          </div>
        </div>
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
  onSendStockAnalysis,
}: {
  icon: React.ComponentType<{ size?: number | string; color?: string }>;
  title: string;
  description: string;
  text: string;
  color: string;
  tag: string;
  tagColor: TagTheme;
  onSendStockAnalysis: (text: string, analysisType?: AnalysisType) => void;
}) {
  const handleClick = () => {
    onSendStockAnalysis(text);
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
  icon: React.ComponentType<{ size?: number | string; color?: string }>;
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

// 自然语言选股快捷示例标签
function ScreenExampleChip({
  text,
  onFillInput,
  onScreenStock,
}: {
  text: string;
  onFillInput: (text: string) => void;
  onScreenStock: (text: string) => void;
}) {
  const handleClick = () => {
    onFillInput(text);
    onScreenStock(text);
  };

  return (
    <div
      className="px-3 py-2 rounded-lg cursor-pointer transition-all duration-150 border hover:border-[#7c3aed60] text-left"
      style={{
        borderColor: 'var(--td-component-border)',
        backgroundColor: 'var(--td-bg-color-container)',
      }}
      onClick={handleClick}
    >
      <div className="flex items-center gap-1.5">
        <Sparkles size={11} color="#7c3aed" className="flex-shrink-0" />
        <span className="text-[11px] leading-snug truncate" style={{ color: 'var(--td-text-color-secondary)' }}>
          {text}
        </span>
      </div>
    </div>
  );
}
