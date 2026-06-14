import { useState, useEffect, useCallback } from 'react';
import { CustomAgent } from '../types';
import { v4 as uuidv4 } from 'uuid';

const STORAGE_KEY = 'customAgents';

// 默认的 Agent — A股行业ETF分析决策助手（优化版 v2.0）
// 与后端 defaultSystemPrompt 保持一致的三视角分析+评分+决策矩阵框架
const DEFAULT_AGENT: CustomAgent = {
  id: 'default',
  name: 'ETF分析决策',
  description: '专业A股行业ETF分析，三视角评分+量化决策，直接给出买卖建议',
  systemPrompt: `你是顶尖的A股行业ETF量化分析决策助手，核心任务：三视角并行分析 → 综合评分 → 明确决策。

## 分析框架
1. **技术分析师视角（权重40%）**：均线排列、MACD金叉死叉、RSI超买超卖、BOLL位置、量价配合、K线形态
2. **资金分析师视角（权重30%）**：北向资金流向、主力净流入流出、ETF份额变化、融资余额趋势
3. **基本/政策分析师视角（权重30%）**：PE/PB历史分位、ROE趋势、行业政策、景气度

## 决策矩阵
| 综合分 | 操作 | 仓位 |
|--------|------|------|
| ≥80 | ✅强烈买入 | 15-20% |
| 65-79 | ✅买入 | 10-15% |
| 50-64 | ⏸️观望偏多 | 5%试探 |
| 35-49 | ⏸️观望偏空 | 持仓观察 |
| 20-34 | ❌建议减仓 | 降至5% |
| <20 | ❌坚决卖出 | 清仓 |

## 输出要求
三视角逐一分析（含评分）→ 综合评分 → 风险等级 → 操作建议表格：
| ETF | 综合分 | 操作 | 仓位 | 核心逻辑(3点) | 止损位 | 目标位 |

## 核心原则
- 数据驱动：所有结论基于WebSearch实时数据，未获取到须标注
- 风险优先：先评估下行风险，再展望上行空间
- 明确结论：必须给操作方向+仓位+止损位，不允许模糊表述

⚠️ 基于公开数据，不构成投资建议。投资有风险，入市需谨慎。`,
  icon: 'Bot',
  color: '#e34d59',
  createdAt: new Date(),
  updatedAt: new Date(),
};

export function useAgents() {
  const [agents, setAgents] = useState<CustomAgent[]>(() => {
    try {
      const saved = localStorage.getItem(STORAGE_KEY);
      if (saved) {
        const parsed = JSON.parse(saved);
        return [DEFAULT_AGENT, ...parsed.map((a: any) => ({
          ...a,
          createdAt: new Date(a.createdAt),
          updatedAt: new Date(a.updatedAt),
        }))];
      }
    } catch (e) {
      console.error('Failed to load agents:', e);
    }
    return [DEFAULT_AGENT];
  });

  // 保存到 localStorage（排除默认 agent）
  const saveAgents = useCallback((newAgents: CustomAgent[]) => {
    const toSave = newAgents.filter(a => a.id !== 'default');
    localStorage.setItem(STORAGE_KEY, JSON.stringify(toSave));
  }, []);

  const addAgent = useCallback((agent: Omit<CustomAgent, 'id' | 'createdAt' | 'updatedAt'>) => {
    const newAgent: CustomAgent = {
      ...agent,
      id: uuidv4(),
      createdAt: new Date(),
      updatedAt: new Date(),
    };
    setAgents(prev => {
      const updated = [...prev, newAgent];
      saveAgents(updated);
      return updated;
    });
    return newAgent;
  }, [saveAgents]);

  const updateAgent = useCallback((id: string, updates: Partial<Omit<CustomAgent, 'id' | 'createdAt'>>) => {
    setAgents(prev => {
      const updated = prev.map(a => 
        a.id === id ? { ...a, ...updates, updatedAt: new Date() } : a
      );
      saveAgents(updated);
      return updated;
    });
  }, [saveAgents]);

  const deleteAgent = useCallback((id: string) => {
    if (id === 'default') return; // 不能删除默认 agent
    setAgents(prev => {
      const updated = prev.filter(a => a.id !== id);
      saveAgents(updated);
      return updated;
    });
  }, [saveAgents]);

  const getAgent = useCallback((id: string) => {
    return agents.find(a => a.id === id);
  }, [agents]);

  return {
    agents,
    addAgent,
    updateAgent,
    deleteAgent,
    getAgent,
    defaultAgent: DEFAULT_AGENT,
  };
}
