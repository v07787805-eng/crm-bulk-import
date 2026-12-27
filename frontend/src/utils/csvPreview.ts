import Papa from 'papaparse';

export const MAX_CSV_FILE_SIZE_BYTES = 50 * 1024 * 1024; // 50 MB backend limit

export interface CsvPreviewResult {
  headers: string[];
  rows: Record<string, string>[];
  hasMoreRows: boolean;
}

export function validateCsvFile(file: File): string | null {
  if (!file.name.toLowerCase().endsWith('.csv')) {
    return 'Only .csv files are supported.';
  }
  if (file.size === 0) {
    return 'The selected CSV file is empty.';
  }
  if (file.size > MAX_CSV_FILE_SIZE_BYTES) {
    return 'File exceeds the 50 MB maximum upload size.';
  }
  return null;
}

/**
 * Parses only the header and up to `maxRows` sample rows from a File stream,
 * keeping memory usage minimal even for 50 MB / 200,000-row CSV files.
 */
export function parseCsvPreview(
  file: File,
  maxRows = 15
): Promise<CsvPreviewResult> {
  return new Promise((resolve, reject) => {
    Papa.parse<Record<string, string>>(file, {
      header: true,
      preview: maxRows + 1,
      skipEmptyLines: 'greedy',
      encoding: 'UTF-8',
      complete: (results) => {
        const headers = (results.meta.fields ?? [])
          .map((h) => h.trim())
          .filter((h) => h.length > 0);

        if (headers.length === 0) {
          reject(new Error('CSV file must contain a valid header row.'));
          return;
        }

        const allRows = results.data ?? [];
        const hasMoreRows = allRows.length > maxRows;
        const sampleRows = allRows.slice(0, maxRows);

        resolve({
          headers,
          rows: sampleRows,
          hasMoreRows,
        });
      },
      error: (err) => {
        reject(new Error(`Failed to parse CSV preview: ${err.message}`));
      },
    });
  });
}
