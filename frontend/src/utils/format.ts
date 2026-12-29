export function formatBytes(bytes: number): string {
  if (bytes === 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  const value = bytes / Math.pow(k, i);
  return `${value.toFixed(i === 0 ? 0 : 1)} ${sizes[i]}`;
}

export function formatNumber(value: number | null | undefined): string {
  if (value === null || value === undefined) return '0';
  return new Intl.NumberFormat('en-US').format(value);
}

const NAIVE_ISO_DATETIME_RE =
  /^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?$/;

export function parseBackendDate(value: string): Date {
  const trimmed = value.trim();
  if (NAIVE_ISO_DATETIME_RE.test(trimmed)) {
    return new Date(`${trimmed.replace(' ', 'T')}Z`);
  }
  return new Date(trimmed);
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '—';
  const date = parseBackendDate(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
}

export function formatRelativeDuration(
  start: string | null | undefined,
  end: string | null | undefined
): string {
  if (!start || !end) return '—';
  const startMs = parseBackendDate(start).getTime();
  const endMs = parseBackendDate(end).getTime();
  if (Number.isNaN(startMs) || Number.isNaN(endMs) || endMs < startMs) return '—';
  const diffSec = Math.round((endMs - startMs) / 1000);
  if (diffSec < 60) return `${diffSec}s`;
  const mins = Math.floor(diffSec / 60);
  const secs = diffSec % 60;
  return `${mins}m ${secs}s`;
}

export function calculateProgress(
  processed: number,
  total: number,
  status: string
): number {
  if (status === 'COMPLETED') return 100;
  if (!total || total <= 0) return 0;
  return Math.min(100, Math.round((processed / total) * 100));
}

export function getEffectiveCreatedCount(job: {
  dryRun: boolean;
  processedRecords: number;
  failedRecords: number;
  createdRecords: number;
}): number {
  if (job.dryRun) {
    return Math.max(0, job.processedRecords - job.failedRecords);
  }
  return job.createdRecords;
}

export function parseMappingRules(raw: string): Record<string, string> {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      const result: Record<string, string> = {};
      for (const [k, v] of Object.entries(parsed)) {
        if (typeof v === 'string') {
          result[k] = v;
        }
      }
      return result;
    }
    return {};
  } catch {
    return {};
  }
}

export function toBackendDateTime(date: Date, endOfDay = false): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  const yyyy = date.getFullYear();
  const mm = pad(date.getMonth() + 1);
  const dd = pad(date.getDate());
  return endOfDay ? `${yyyy}-${mm}-${dd}T23:59:59` : `${yyyy}-${mm}-${dd}T00:00:00`;
}
