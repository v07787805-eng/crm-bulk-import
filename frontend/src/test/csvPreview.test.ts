import { describe, expect, it } from 'vitest';
import {
  MAX_CSV_FILE_SIZE_BYTES,
  parseCsvPreview,
  validateCsvFile,
} from '../utils/csvPreview';

describe('csvPreview', () => {
  it('validates file extension, emptiness, and 50 MB size limit', () => {
    expect(
      validateCsvFile(new File(['a,b\n1,2'], 'UPPER.CSV', { type: 'text/csv' }))
    ).toBeNull();

    const oversized = new File(['a,b\n1,2'], 'huge.csv', { type: 'text/csv' });
    Object.defineProperty(oversized, 'size', {
      value: MAX_CSV_FILE_SIZE_BYTES + 1,
    });
    expect(validateCsvFile(oversized)).toBe(
      'File exceeds the 50 MB maximum upload size.'
    );
  });

  it('parses valid CSV headers and sample rows', async () => {
    const file = new File(
      [' Customer ID , Name , Email \nC1,Alice,a@b.com\nC2,Bob,b@c.com\n'],
      'sample.csv',
      { type: 'text/csv' }
    );

    const preview = await parseCsvPreview(file, 10);
    expect(preview.headers).toEqual(['Customer ID', 'Name', 'Email']);
    expect(preview.rows).toHaveLength(2);
    expect(preview.hasMoreRows).toBe(false);
  });

  it('truncates preview at maxRows and sets hasMoreRows for large inputs', async () => {
    const lines = ['Customer ID,Name,Email'];
    for (let i = 1; i <= 30; i++) {
      lines.push(`C${i},User ${i},u${i}@example.com`);
    }
    const file = new File([lines.join('\n')], 'large.csv', { type: 'text/csv' });

    const preview = await parseCsvPreview(file, 15);
    expect(preview.rows).toHaveLength(15);
    expect(preview.hasMoreRows).toBe(true);
  });

  it('rejects empty CSV or blank header row and documents duplicate-header renaming', async () => {
    const emptyFile = new File(['   \n  '], 'blank.csv', { type: 'text/csv' });
    await expect(parseCsvPreview(emptyFile)).rejects.toThrow(
      'CSV file must contain a valid header row.'
    );

    const blankHeader = new File(['   '], 'blank-header.csv', {
      type: 'text/csv',
    });
    await expect(parseCsvPreview(blankHeader)).rejects.toThrow(
      'CSV file must contain a valid header row.'
    );

    const duplicateBlankHeaders = new File([',,\n1,2,3'], 'dup-blank.csv', {
      type: 'text/csv',
    });
    const result = await parseCsvPreview(duplicateBlankHeaders);
    expect(result.headers).toEqual(['_1', '_2']);
  });
});
