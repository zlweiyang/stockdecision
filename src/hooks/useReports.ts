import { useState, useCallback, useEffect } from 'react';
import { ScheduledReport, ScheduleType, ReportRun, ReportFile, QQOpenId } from '../types';

interface UseReportsReturn {
  reports: ScheduledReport[];
  isLoading: boolean;
  error: string | null;
  fetchReports: () => Promise<void>;
  createReport: (data: {
    name: string;
    prompt: string;
    schedule_type: ScheduleType;
    schedule_value: string;
    timezone?: string;
    model?: string;
    qq_target_type?: 'group' | 'user';
    qq_target_id?: string;
  }) => Promise<ScheduledReport>;
  updateReport: (id: string, data: Partial<{
    name: string;
    prompt: string;
    schedule_type: ScheduleType;
    schedule_value: string;
    timezone: string;
    model: string;
    qq_target_type: 'group' | 'user';
    qq_target_id: string;
    active: boolean;
  }>) => Promise<void>;
  deleteReport: (id: string) => Promise<void>;
  runReport: (id: string) => Promise<{ success: boolean; error?: string }>;
  getReportRuns: (id: string) => Promise<ReportRun[]>;
  getReportRunById: (runId: string) => Promise<ReportRun>;
  testQQ: (targetType: 'group' | 'user', targetId: string) => Promise<{ success: boolean; message: string }>;
  getQQStatus: () => Promise<{ configured: boolean; hasAppId: boolean; hasSecret: boolean }>;
  getOpenIds: () => Promise<QQOpenId[]>;
  getReportFiles: () => Promise<ReportFile[]>;
  getReportFileContent: (name: string) => Promise<string>;
  getReportFileDownloadUrl: (name: string) => string;
}

export function useReports(): UseReportsReturn {
  const [reports, setReports] = useState<ScheduledReport[]>([]);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const fetchReports = useCallback(async () => {
    setIsLoading(true);
    setError(null);
    try {
      const res = await fetch('/api/reports');
      const data = await res.json();
      if (data.reports) setReports(data.reports);
    } catch (err: any) {
      setError(err.message);
    } finally {
      setIsLoading(false);
    }
  }, []);

  const createReport = useCallback(async (reportData: {
    name: string;
    prompt: string;
    schedule_type: ScheduleType;
    schedule_value: string;
    timezone?: string;
    model?: string;
    qq_target_type?: 'group' | 'user';
    qq_target_id?: string;
  }) => {
    const res = await fetch('/api/reports', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(reportData),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.error);
    await fetchReports();
    return data.report;
  }, [fetchReports]);

  const updateReport = useCallback(async (id: string, data: any) => {
    const res = await fetch(`/api/reports/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(data),
    });
    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.error);
    }
    await fetchReports();
  }, [fetchReports]);

  const deleteReport = useCallback(async (id: string) => {
    const res = await fetch(`/api/reports/${id}`, { method: 'DELETE' });
    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.error);
    }
    await fetchReports();
  }, [fetchReports]);

  const runReport = useCallback(async (id: string) => {
    const res = await fetch(`/api/reports/${id}/run`, { method: 'POST' });
    return res.json();
  }, []);

  const getReportRuns = useCallback(async (id: string) => {
    const res = await fetch(`/api/reports/${id}/runs`);
    const data = await res.json();
    return data.runs || [];
  }, []);

  const testQQ = useCallback(async (targetType: 'group' | 'user', targetId: string) => {
    const res = await fetch('/api/reports/test-qq', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ target_type: targetType, target_id: targetId }),
    });
    return res.json();
  }, []);

  const getQQStatus = useCallback(async () => {
    const res = await fetch('/api/reports/qq-status');
    return res.json();
  }, []);

  const getOpenIds = useCallback(async () => {
    const res = await fetch('/api/qq/openids');
    const data = await res.json();
    return data.openids || [];
  }, []);

  const getReportRunById = useCallback(async (runId: string) => {
    const res = await fetch(`/api/reports/runs/${runId}`);
    const data = await res.json();
    if (!res.ok) throw new Error(data.error);
    return data.run as ReportRun;
  }, []);

  const getReportFiles = useCallback(async () => {
    const res = await fetch('/api/reports/files');
    const data = await res.json();
    return data.files || [];
  }, []);

  const getReportFileContent = useCallback(async (name: string) => {
    const res = await fetch(`/api/reports/files/${encodeURIComponent(name)}`);
    if (!res.ok) throw new Error('读取文件失败');
    return res.text();
  }, []);

  const getReportFileDownloadUrl = useCallback((name: string) => {
    return `/api/reports/files/${encodeURIComponent(name)}?download=1`;
  }, []);

  useEffect(() => {
    fetchReports();
  }, [fetchReports]);

  return {
    reports,
    isLoading,
    error,
    fetchReports,
    createReport,
    updateReport,
    deleteReport,
    runReport,
    getReportRuns,
    getReportRunById,
    testQQ,
    getQQStatus,
    getOpenIds,
    getReportFiles,
    getReportFileContent,
    getReportFileDownloadUrl,
  };
}
