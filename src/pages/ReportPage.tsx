import { useState, useEffect, useCallback } from 'react';
import { Button, Dialog, Input, Select, Textarea, Tag, MessagePlugin, Popconfirm, Switch, Space, Loading } from 'tdesign-react';
import { AddIcon, DeleteIcon, TimeIcon, ChevronRightIcon, RefreshIcon, FileIcon, DownloadIcon } from 'tdesign-icons-react';
import { Bot, Send, Play, CheckCircle2, XCircle, AlertCircle, Loader2, Users, Copy, FileDown, Eye, FolderOpen } from 'lucide-react';
import { useReports } from '../hooks/useReports';
import { ScheduledReport, ScheduleType, ReportFormData, ReportRun, ReportFile, QQOpenId } from '../types';

const SCHEDULE_TYPE_OPTIONS = [
  { label: 'Cron 表达式', value: 'cron' },
  { label: '固定间隔', value: 'every' },
  { label: '一次性', value: 'once' },
];

const TARGET_TYPE_OPTIONS = [
  { label: 'QQ 群聊', value: 'group' },
  { label: 'QQ 私聊', value: 'user' },
];

// Cron 快捷预设
const CRON_PRESETS = [
  { label: '每天 08:00', value: '0 8 * * *' },
  { label: '每天 18:00', value: '0 18 * * *' },
  { label: '每周一 08:00', value: '0 8 * * 1' },
  { label: '每周五 15:00', value: '0 15 * * 5' },
  { label: '每月1日 08:00', value: '0 8 1 * *' },
];

const INTERVAL_PRESETS = [
  { label: '每30分钟', value: '30m' },
  { label: '每1小时', value: '1h' },
  { label: '每2小时', value: '2h' },
  { label: '每6小时', value: '6h' },
  { label: '每12小时', value: '12h' },
];

const INITIAL_FORM: ReportFormData = {
  name: '',
  prompt: '',
  schedule_type: 'cron',
  schedule_value: '0 8 * * *',
  timezone: 'Asia/Shanghai',
  model: 'claude-sonnet-4',
  qq_target_type: 'group',
  qq_target_id: '',
};

export function ReportPage() {
  const {
    reports, isLoading, error,
    createReport, updateReport, deleteReport, runReport,
    testQQ, getQQStatus, getOpenIds,
    getReportRunById,
    getReportFiles, getReportFileContent, getReportFileDownloadUrl,
  } = useReports();

  const [showForm, setShowForm] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form, setForm] = useState<ReportFormData>(INITIAL_FORM);
  const [submitting, setSubmitting] = useState(false);
  const [runningId, setRunningId] = useState<string | null>(null);
  const [detailId, setDetailId] = useState<string | null>(null);

  // 报告详情查看
  const [viewRun, setViewRun] = useState<ReportRun | null>(null);
  const [viewLoading, setViewLoading] = useState(false);

  // 本地报告文件
  const [localFiles, setLocalFiles] = useState<ReportFile[]>([]);
  const [viewFileContent, setViewFileContent] = useState<string | null>(null);
  const [viewFileName, setViewFileName] = useState<string | null>(null);
  const [fileViewLoading, setFileViewLoading] = useState(false);

  // QQ 状态
  const [qqConfigured, setQqConfigured] = useState(false);
  const [openIds, setOpenIds] = useState<QQOpenId[]>([]);
  useEffect(() => {
    getQQStatus().then(s => {
      setQqConfigured(s.configured);
      if (s.configured) {
        getOpenIds().then(setOpenIds).catch(() => {});
      }
    }).catch(() => {});
  }, [getQQStatus, getOpenIds]);

  const refreshOpenIds = useCallback(async () => {
    const ids = await getOpenIds();
    setOpenIds(ids);
  }, [getOpenIds]);

  // 加载本地报告文件列表
  const refreshLocalFiles = useCallback(async () => {
    try {
      const files = await getReportFiles();
      setLocalFiles(files);
    } catch {}
  }, [getReportFiles]);

  useEffect(() => {
    refreshLocalFiles();
  }, [refreshLocalFiles]);

  // 查看报告运行记录的完整内容
  const handleViewRunContent = async (runId: string) => {
    setViewLoading(true);
    try {
      const run = await getReportRunById(runId);
      setViewRun(run);
    } catch (err: any) {
      MessagePlugin.error(err.message || '获取报告内容失败');
    } finally {
      setViewLoading(false);
    }
  };

  // 查看本地 .md 文件内容
  const handleViewFileContent = async (fileName: string) => {
    setFileViewLoading(true);
    try {
      const content = await getReportFileContent(fileName);
      setViewFileContent(content);
      setViewFileName(fileName);
    } catch (err: any) {
      MessagePlugin.error(err.message || '读取文件失败');
    } finally {
      setFileViewLoading(false);
    }
  };

  const handleOpenCreate = () => {
    setEditingId(null);
    setForm(INITIAL_FORM);
    setShowForm(true);
  };

  const handleOpenEdit = (report: ScheduledReport) => {
    setEditingId(report.id);
    setForm({
      name: report.name,
      prompt: report.prompt,
      schedule_type: report.schedule_type,
      schedule_value: report.schedule_value,
      timezone: report.timezone,
      model: report.model,
      qq_target_type: report.qq_target_type,
      qq_target_id: report.qq_target_id || '',
    });
    setShowForm(true);
  };

  const handleSubmit = async () => {
    if (!form.name.trim() || !form.prompt.trim() || !form.schedule_value.trim()) {
      MessagePlugin.warning('请填写完整信息');
      return;
    }
    setSubmitting(true);
    try {
      if (editingId) {
        await updateReport(editingId, form);
        MessagePlugin.success('报告已更新');
      } else {
        await createReport(form);
        MessagePlugin.success('报告已创建');
      }
      setShowForm(false);
    } catch (err: any) {
      MessagePlugin.error(err.message || '操作失败');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDelete = async (id: string) => {
    try {
      await deleteReport(id);
      MessagePlugin.success('已删除');
    } catch (err: any) {
      MessagePlugin.error(err.message);
    }
  };

  const handleRun = async (id: string) => {
    setRunningId(id);
    try {
      const result = await runReport(id);
      if (result.success) {
        MessagePlugin.success('报告已执行');
      } else {
        MessagePlugin.error(result.error || '执行失败');
      }
    } catch (err: any) {
      MessagePlugin.error(err.message);
    } finally {
      setRunningId(null);
    }
  };

  const handleToggleActive = async (report: ScheduledReport) => {
    try {
      await updateReport(report.id, { active: !report.active });
    } catch (err: any) {
      MessagePlugin.error(err.message);
    }
  };

  const handleTestQQ = async () => {
    if (!form.qq_target_id) {
      MessagePlugin.warning('请先填写 QQ 目标 ID');
      return;
    }
    try {
      const result = await testQQ(form.qq_target_type, form.qq_target_id);
      if (result.success) {
        MessagePlugin.success('测试消息已发送');
      } else {
        MessagePlugin.error(result.message);
      }
    } catch (err: any) {
      MessagePlugin.error(err.message);
    }
  };

  const formatTime = (iso: string | null) => {
    if (!iso) return '-';
    return new Date(iso).toLocaleString('zh-CN');
  };

  const statusIcon = (status: string | null) => {
    switch (status) {
      case 'success': return <CheckCircle2 size={14} color="#00a870" />;
      case 'error': return <XCircle size={14} color="#e34d59" />;
      default: return <AlertCircle size={14} color="#999" />;
    }
  };

  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="max-w-3xl mx-auto">
        {/* 头部 */}
        <div className="flex items-center justify-between mb-6">
          <div>
            <h2 className="text-lg font-bold" style={{ color: 'var(--td-text-color-primary)' }}>
              定时报告
            </h2>
            <p className="text-xs mt-1" style={{ color: 'var(--td-text-color-secondary)' }}>
              AI 定时生成A股分析报告，自动推送到 QQ 群聊
            </p>
          </div>
          <Button icon={<AddIcon />} onClick={handleOpenCreate}>
            创建报告
          </Button>
        </div>

        {/* QQ 配置提示 */}
        {!qqConfigured && (
          <div
            className="p-3 rounded-lg mb-4 text-xs flex items-start gap-2"
            style={{ background: '#fef3e6', border: '1px solid #ffd591' }}
          >
            <AlertCircle size={14} color="#e37318" className="flex-shrink-0 mt-0.5" />
            <div>
              <span style={{ color: '#ad5700' }}>
                QQ Bot 未配置，报告无法推送到 QQ。
                请在 <code style={{ background: '#ffe7ba', padding: '1px 4px', borderRadius: 3 }}>.env</code> 中设置
                <code style={{ background: '#ffe7ba', padding: '1px 4px', borderRadius: 3 }}>QQ_BOT_APP_ID</code> 和
                <code style={{ background: '#ffe7ba', padding: '1px 4px', borderRadius: 3 }}>QQ_BOT_CLIENT_SECRET</code>
              </span>
            </div>
          </div>
        )}

        {/* 报告列表 */}
        {isLoading && reports.length === 0 ? (
          <div className="text-center py-12" style={{ color: 'var(--td-text-color-placeholder)' }}>
            <Loader2 size={24} className="mx-auto mb-3 animate-spin" />
            <p className="text-sm">加载中...</p>
          </div>
        ) : reports.length === 0 ? (
          <div
            className="text-center py-12 rounded-xl"
            style={{ backgroundColor: 'var(--td-bg-color-container)' }}
          >
            <TimeIcon size="40px" style={{ color: 'var(--td-text-color-placeholder)', marginBottom: 12 }} />
            <p className="text-sm mb-4" style={{ color: 'var(--td-text-color-secondary)' }}>
              暂无定时报告，点击上方按钮创建一个
            </p>
          </div>
        ) : (
          <div className="space-y-3">
            {reports.map(report => (
              <div
                key={report.id}
                className="rounded-xl p-4 border"
                style={{
                  backgroundColor: 'var(--td-bg-color-container)',
                  borderColor: 'var(--td-component-border)',
                  opacity: report.active ? 1 : 0.55,
                }}
              >
                <div className="flex items-start justify-between gap-3">
                  <div className="flex-1 min-w-0">
                    <div className="flex items-center gap-2 mb-1.5">
                      <h3
                        className="text-sm font-semibold truncate"
                        style={{ color: 'var(--td-text-color-primary)' }}
                      >
                        {report.name}
                      </h3>
                      <Tag
                        size="small"
                        theme={report.active ? 'success' : 'default'}
                        variant="light"
                      >
                        {report.active ? '运行中' : '已暂停'}
                      </Tag>
                      <Tag size="small" variant="outline">
                        {report.schedule_type === 'cron' ? 'Cron' : report.schedule_type === 'every' ? '间隔' : '单次'}
                      </Tag>
                    </div>
                    <p
                      className="text-xs mb-2 line-clamp-2"
                      style={{ color: 'var(--td-text-color-secondary)' }}
                    >
                      {report.prompt.slice(0, 120)}
                    </p>
                    <div className="flex items-center gap-3 text-[11px]" style={{ color: 'var(--td-text-color-placeholder)' }}>
                      <span>
                        {report.schedule_type === 'cron'
                          ? `Cron: ${report.schedule_value}`
                          : report.schedule_type === 'once'
                          ? `时间: ${formatTime(report.schedule_value)}`
                          : `每 ${report.schedule_value}`}
                      </span>
                      {report.next_run_at && (
                        <span>下次: {formatTime(report.next_run_at)}</span>
                      )}
                      {report.last_status && (
                        <span className="flex items-center gap-1">
                          {statusIcon(report.last_status)}
                          上次: {formatTime(report.last_run_at)}
                        </span>
                      )}
                    </div>
                  </div>

                  {/* 操作按钮 */}
                  <div className="flex items-center gap-1 flex-shrink-0">
                    {/* 查看最近报告 */}
                    {report.recentRuns && report.recentRuns.length > 0 && (
                      <Button
                        size="small"
                        variant="text"
                        icon={<Eye size={14} />}
                        onClick={() => handleViewRunContent(report.recentRuns![0].id)}
                        title="查看最近报告内容"
                      />
                    )}
                    <Switch
                      size="small"
                      value={!!report.active}
                      onChange={() => handleToggleActive(report)}
                    />
                    <Button
                      size="small"
                      variant="text"
                      icon={runningId === report.id ? <Loader2 size={14} className="animate-spin" /> : <Play size={14} />}
                      onClick={() => handleRun(report.id)}
                      disabled={runningId === report.id}
                      title="立即执行"
                    />
                    <Button
                      size="small"
                      variant="text"
                      onClick={() => handleOpenEdit(report)}
                      title="编辑"
                    >
                      编辑
                    </Button>
                    <Popconfirm content="确定删除此报告？" onConfirm={() => handleDelete(report.id)}>
                      <Button size="small" variant="text" theme="danger" icon={<DeleteIcon />} title="删除" />
                    </Popconfirm>
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}

        {/* 创建/编辑弹窗 */}
        <Dialog
          visible={showForm}
          onClose={() => setShowForm(false)}
          header={editingId ? '编辑定时报告' : '创建定时报告'}
          width={640}
          footer={
            <Space>
              <Button variant="outline" onClick={() => setShowForm(false)}>取消</Button>
              <Button onClick={handleSubmit} loading={submitting}>
                {editingId ? '保存' : '创建'}
              </Button>
            </Space>
          }
        >
          <div className="space-y-4 py-2">
            {/* 报告名称 */}
            <div>
              <label className="text-xs font-medium mb-1 block" style={{ color: 'var(--td-text-color-secondary)' }}>
                报告名称
              </label>
              <Input
                value={form.name}
                onChange={v => setForm(f => ({ ...f, name: v as string }))}
                placeholder="如：每日A股收盘简报"
              />
            </div>

            {/* 自然语言描述 */}
            <div>
              <label className="text-xs font-medium mb-1 block" style={{ color: 'var(--td-text-color-secondary)' }}>
                报告内容描述（自然语言）
              </label>
              <Textarea
                value={form.prompt}
                onChange={v => setForm(f => ({ ...f, prompt: v as string }))}
                placeholder={`例如：\n帮我生成一份A股收盘简报，包含：\n1. 今日主要指数涨跌\n2. 涨幅前5的行业板块\n3. 北向资金净流向\n4. 明日关注要点`}
                autosize={{ minRows: 4, maxRows: 8 }}
              />
              <p className="text-[11px] mt-1" style={{ color: 'var(--td-text-color-placeholder)' }}>
                用自然语言描述你想要的报告内容，AI 将根据描述生成报告
              </p>
            </div>

            {/* 调度类型 */}
            <div>
              <label className="text-xs font-medium mb-1 block" style={{ color: 'var(--td-text-color-secondary)' }}>
                调度类型
              </label>
              <Select
                value={form.schedule_type}
                onChange={v => {
                  const type = v as ScheduleType;
                  const defaultVal = type === 'cron' ? '0 8 * * *' : type === 'every' ? '1h' : '';
                  setForm(f => ({ ...f, schedule_type: type, schedule_value: defaultVal }));
                }}
                options={SCHEDULE_TYPE_OPTIONS}
                style={{ width: 200 }}
              />
            </div>

            {/* 调度值 */}
            <div>
              <label className="text-xs font-medium mb-1 block" style={{ color: 'var(--td-text-color-secondary)' }}>
                {form.schedule_type === 'cron' ? 'Cron 表达式' : form.schedule_type === 'every' ? '执行间隔' : '执行时间'}
              </label>
              {form.schedule_type === 'once' ? (
                <Input
                  value={form.schedule_value}
                  onChange={v => setForm(f => ({ ...f, schedule_value: v as string }))}
                  placeholder="2026-06-15T09:00:00"
                />
              ) : (
                <Input
                  value={form.schedule_value}
                  onChange={v => setForm(f => ({ ...f, schedule_value: v as string }))}
                  placeholder={form.schedule_type === 'cron' ? '分 时 日 月 星期' : '如 30m, 1h, 6h'}
                />
              )}
              {/* 快捷预设 */}
              <div className="flex flex-wrap gap-1 mt-1.5">
                {(form.schedule_type === 'cron' ? CRON_PRESETS : INTERVAL_PRESETS).map(preset => (
                  <Tag
                    key={preset.value}
                    size="small"
                    variant={form.schedule_value === preset.value ? 'dark' : 'outline'}
                    theme={form.schedule_value === preset.value ? 'primary' : 'default'}
                    style={{ cursor: 'pointer' }}
                    onClick={() => setForm(f => ({ ...f, schedule_value: preset.value }))}
                  >
                    {preset.label}
                  </Tag>
                ))}
              </div>
            </div>

            {/* QQ 推送设置 */}
            <div className="p-3 rounded-lg" style={{ backgroundColor: 'var(--td-bg-color-component)' }}>
              <div className="flex items-center gap-2 mb-3">
                <Send size={14} color="#12b7f5" />
                <span className="text-xs font-medium" style={{ color: 'var(--td-text-color-secondary)' }}>
                  QQ 推送设置 {!qqConfigured && <span style={{ color: '#e37318' }}>（未配置 QQ Bot）</span>}
                </span>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-[11px] mb-0.5 block" style={{ color: 'var(--td-text-color-placeholder)' }}>
                    推送目标
                  </label>
                  <Select
                    value={form.qq_target_type}
                    onChange={v => setForm(f => ({ ...f, qq_target_type: v as 'group' | 'user' }))}
                    options={TARGET_TYPE_OPTIONS}
                    size="small"
                    style={{ width: '100%' }}
                  />
                </div>
                <div>
                  <label className="text-[11px] mb-0.5 block" style={{ color: 'var(--td-text-color-placeholder)' }}>
                    {form.qq_target_type === 'group' ? '群 OpenID' : '用户 OpenID'}
                  </label>
                  <Input
                    value={form.qq_target_id}
                    onChange={v => setForm(f => ({ ...f, qq_target_id: v as string }))}
                    placeholder={form.qq_target_type === 'group' ? '群聊 OpenID' : '用户 OpenID'}
                    size="small"
                  />
                </div>
              </div>

              {/* ⚠️ 私聊提示 */}
              {form.qq_target_type === 'user' && (
                <div className="mt-2 p-2 rounded text-[11px]" style={{ background: '#fff7e6', border: '1px solid #ffd591', color: '#ad5700' }}>
                  ⚠️ <strong>私聊限制：</strong>QQ 已关闭主动推送。请确保已在 QQ 中给机器人发过消息，系统将使用 Wakeup 召回模式发送报告。
                </div>
              )}

              {/* 已捕获的用户 OpenID 列表 */}
              {form.qq_target_type === 'user' && openIds.length > 0 && (
                <div className="mt-2">
                  <div className="flex items-center gap-1 mb-1.5">
                    <Users size={12} style={{ color: 'var(--td-text-color-placeholder)' }} />
                    <span className="text-[11px]" style={{ color: 'var(--td-text-color-placeholder)' }}>
                      已捕获的QQ用户（点击填入）：
                    </span>
                    <Button
                      size="small"
                      variant="text"
                      onClick={refreshOpenIds}
                      title="刷新"
                      style={{ padding: '0 4px', minWidth: 'auto' }}
                    >
                      <RefreshIcon size="12px" />
                    </Button>
                  </div>
                  <div className="flex flex-wrap gap-1">
                    {openIds.map(o => (
                      <Tag
                        key={o.id}
                        size="small"
                        variant={form.qq_target_id === o.openid ? 'dark' : 'outline'}
                        theme={form.qq_target_id === o.openid ? 'primary' : 'default'}
                        style={{ cursor: 'pointer' }}
                        onClick={() => {
                          setForm(f => ({ ...f, qq_target_id: o.openid }));
                          if (o.openid) {
                            navigator.clipboard.writeText(o.openid).catch(() => {});
                          }
                        }}
                        title={`来源: ${o.source} | 首次: ${new Date(o.first_seen_at).toLocaleString('zh-CN')}`}
                      >
                        {o.nickname || o.openid.slice(0, 16) + '...'}
                      </Tag>
                    ))}
                  </div>
                </div>
              )}

              {form.qq_target_type === 'user' && openIds.length === 0 && qqConfigured && (
                <div className="mt-2 p-2 rounded text-[11px]" style={{ background: 'var(--td-bg-color-component)', border: '1px dashed var(--td-component-border)', color: 'var(--td-text-color-placeholder)' }}>
                  💡 <strong>如何获取 OpenID？</strong><br />
                  在QQ中搜索你的Bot并向它发送一条消息，<br />
                  系统会自动捕获你的真实 OpenID 并显示在这里。
                </div>
              )}

              <Button
                size="small"
                variant="outline"
                onClick={handleTestQQ}
                disabled={!qqConfigured || !form.qq_target_id}
                style={{ marginTop: 8 }}
              >
                <Send size={12} style={{ marginRight: 4 }} />
                测试发送
              </Button>
            </div>
          </div>
        </Dialog>

        {/* 报告运行记录内容查看 */}
        <Dialog
          visible={viewRun !== null}
          onClose={() => setViewRun(null)}
          header="📄 报告内容"
          width={800}
          footer={
            <Space>
              {viewRun?.content && (
                <Button
                  variant="outline"
                  icon={<DownloadIcon />}
                  onClick={() => {
                    if (!viewRun?.content) return;
                    const blob = new Blob([viewRun.content], { type: 'text/markdown;charset=utf-8' });
                    const url = URL.createObjectURL(blob);
                    const a = document.createElement('a');
                    a.href = url;
                    a.download = `report_${viewRun.report_id?.slice(0, 8) || 'unknown'}_${new Date(viewRun.started_at).toISOString().slice(0, 10)}.md`;
                    a.click();
                    URL.revokeObjectURL(url);
                  }}
                >
                  下载 .md
                </Button>
              )}
              <Button variant="outline" onClick={() => setViewRun(null)}>关闭</Button>
            </Space>
          }
        >
          <div className="max-h-[60vh] overflow-y-auto">
            {viewLoading ? (
              <div className="flex items-center justify-center py-12"><Loading /></div>
            ) : viewRun ? (
              <div>
                <div className="text-xs mb-3" style={{ color: 'var(--td-text-color-placeholder)' }}>
                  运行时间: {new Date(viewRun.started_at).toLocaleString('zh-CN')}
                  &nbsp;|&nbsp;状态: {viewRun.status === 'success' ? '✅ 成功' : viewRun.status === 'error' ? '❌ 失败' : '⏳ 运行中'}
                </div>
                {viewRun.error && (
                  <div className="p-3 rounded-lg mb-3 text-sm" style={{ background: '#fef0f0', border: '1px solid #fbc4c4', color: '#e34d59' }}>
                    {viewRun.error}
                  </div>
                )}
                <div
                  className="p-4 rounded-lg text-sm whitespace-pre-wrap font-mono leading-relaxed"
                  style={{ backgroundColor: 'var(--td-bg-color-component)', color: 'var(--td-text-color-primary)', maxHeight: '50vh', overflowY: 'auto' }}
                >
                  {viewRun.content || '(无内容)'}
                </div>
              </div>
            ) : null}
          </div>
        </Dialog>

        {/* 本地 .md 文件内容查看 */}
        <Dialog
          visible={viewFileContent !== null}
          onClose={() => { setViewFileContent(null); setViewFileName(null); }}
          header={
            <div className="flex items-center gap-2">
              <FileIcon /> {viewFileName}
            </div>
          }
          width={800}
          footer={
            <Space>
              {viewFileName && (
                <a href={getReportFileDownloadUrl(viewFileName)} download={viewFileName}>
                  <Button variant="outline" icon={<DownloadIcon />}>下载 .md</Button>
                </a>
              )}
              <Button variant="outline" onClick={() => { setViewFileContent(null); setViewFileName(null); }}>关闭</Button>
            </Space>
          }
        >
          <div className="max-h-[60vh] overflow-y-auto">
            {fileViewLoading ? (
              <div className="flex items-center justify-center py-12"><Loading /></div>
            ) : (
              <div
                className="p-4 rounded-lg text-sm whitespace-pre-wrap font-mono leading-relaxed"
                style={{ backgroundColor: 'var(--td-bg-color-component)', color: 'var(--td-text-color-primary)' }}
              >
                {viewFileContent}
              </div>
            )}
          </div>
        </Dialog>

        {/* 本地保存的报告文件 */}
        {localFiles.length > 0 && (
          <div className="mt-8">
            <div className="flex items-center justify-between mb-3">
              <h3 className="text-sm font-bold" style={{ color: 'var(--td-text-color-primary)' }}>
                <FolderOpen size={14} className="inline mr-1.5" />
                本地报告文件
              </h3>
              <Button size="small" variant="text" onClick={refreshLocalFiles} icon={<RefreshIcon />} />
            </div>
            <div className="rounded-xl border" style={{ backgroundColor: 'var(--td-bg-color-container)', borderColor: 'var(--td-component-border)' }}>
              {localFiles.slice(0, 10).map(file => (
                <div
                  key={file.name}
                  className="flex items-center justify-between px-4 py-2.5 border-b last:border-b-0"
                  style={{ borderColor: 'var(--td-component-border)' }}
                >
                  <div className="flex items-center gap-2 min-w-0">
                    <FileIcon size="14px" style={{ color: 'var(--td-text-color-placeholder)', flexShrink: 0 }} />
                    <span className="text-xs truncate" style={{ color: 'var(--td-text-color-primary)' }} title={file.name}>
                      {file.name}
                    </span>
                    <span className="text-[11px] flex-shrink-0" style={{ color: 'var(--td-text-color-placeholder)' }}>
                      {(file.size / 1024).toFixed(1)}KB · {new Date(file.mtime).toLocaleString('zh-CN')}
                    </span>
                  </div>
                  <div className="flex items-center gap-1 flex-shrink-0 ml-2">
                    <Button
                      size="small"
                      variant="text"
                      onClick={() => handleViewFileContent(file.name)}
                      icon={<Eye size={12} />}
                      title="查看"
                    />
                    <a href={getReportFileDownloadUrl(file.name)} download={file.name}>
                      <Button size="small" variant="text" icon={<DownloadIcon />} title="下载" />
                    </a>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
