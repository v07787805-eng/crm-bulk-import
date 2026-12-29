import { describe, expect, it } from 'vitest';
import { validateCsvFile } from '../utils/csvPreview';
import {
  calculateProgress,
  formatBytes,
  formatDateTime,
  formatNumber,
  formatRelativeDuration,
  getEffectiveCreatedCount,
  parseMappingRules,
  toBackendDateTime,
} from '../utils/format';

describe('format utilities', () => {
  it('formats bytes cleanly', () => {
    expect(formatBytes(0)).toBe('0 B');
    expect(formatBytes(1024)).toBe('1.0 KB');
    expect(formatBytes(5 * 1024 * 1024)).toBe('5.0 MB');
  });

  it('calculates progress accurately', () => {
    expect(calculateProgress(0, 0, 'QUEUED')).toBe(0);
    expect(calculateProgress(500, 1000, 'PROCESSING')).toBe(50);
    expect(calculateProgress(1000, 1000, 'COMPLETED')).toBe(100);
  });

  it('calculates simulated valid count for dry-run jobs without modifying createdRecords', () => {
    expect(
      getEffectiveCreatedCount({
        dryRun: true,
        processedRecords: 5,
        createdRecords: 0,
        failedRecords: 0,
      })
    ).toBe(5);

    expect(
      getEffectiveCreatedCount({
        dryRun: true,
        processedRecords: 10,
        createdRecords: 0,
        failedRecords: 3,
      })
    ).toBe(7);

    expect(
      getEffectiveCreatedCount({
        dryRun: false,
        processedRecords: 10,
        createdRecords: 8,
        failedRecords: 2,
      })
    ).toBe(8);
  });

  it('parses valid mapping rules JSON', () => {
    const rules = parseMappingRules(
      '{"external_ref":"Customer ID","email":"Email"}'
    );
    expect(rules.external_ref).toBe('Customer ID');
    expect(rules.email).toBe('Email');
  });

  it('returns empty object on invalid mapping JSON', () => {
    expect(parseMappingRules('not-json')).toEqual({});
    expect(parseMappingRules('[1, 2, 3]')).toEqual({});
  });

  it('formats numbers, dates, durations, and backend datetimes safely', () => {
    expect(formatNumber(null)).toBe('0');
    expect(formatNumber(undefined)).toBe('0');
    expect(formatNumber(100000)).toBe('100,000');

    expect(formatDateTime(null)).toBe('—');
    expect(formatDateTime(undefined)).toBe('—');
    expect(formatDateTime('invalid-date')).toBe('invalid-date');
    expect(formatDateTime('2026-12-27T10:15:30')).not.toBe('—');
    expect(formatDateTime('2026-12-27T10:15:30')).toBe(
      formatDateTime('2026-12-27T10:15:30Z')
    );

    expect(formatRelativeDuration(null, '2026-12-27T10:00:00')).toBe('—');
    expect(formatRelativeDuration('bad', '2026-12-27T10:00:00')).toBe('—');
    expect(
      formatRelativeDuration('2026-12-27T10:05:00', '2026-12-27T10:00:00')
    ).toBe('—');
    expect(
      formatRelativeDuration('2026-12-27T10:00:00', '2026-12-27T10:00:42')
    ).toBe('42s');
    expect(
      formatRelativeDuration('2026-12-27T10:00:00', '2026-12-27T10:02:15')
    ).toBe('2m 15s');

    const date = new Date(2026, 0, 5); // Jan 5, 2026
    expect(toBackendDateTime(date, false)).toBe('2026-01-05T00:00:00');
    expect(toBackendDateTime(date, true)).toBe('2026-01-05T23:59:59');
  });
});

describe('validateCsvFile', () => {
  it('rejects non-csv extensions', () => {
    const file = new File(['a,b\n1,2'], 'test.xlsx', { type: 'text/plain' });
    expect(validateCsvFile(file)).toBe('Only .csv files are supported.');
  });

  it('rejects empty files', () => {
    const file = new File([], 'empty.csv', { type: 'text/csv' });
    expect(validateCsvFile(file)).toBe('The selected CSV file is empty.');
  });

  it('accepts valid csv files', () => {
    const file = new File(['Customer ID,Name,Email\n1,Alice,a@b.com'], 'ok.csv', {
      type: 'text/csv',
    });
    expect(validateCsvFile(file)).toBeNull();
  });
});
