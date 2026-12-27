import fs from 'node:fs';
import path from 'node:path';

export const STANDARD_HEADERS = ['Customer ID', 'Name', 'Email', 'Phone', 'Country'];

export function buildValidCsv(rowCount: number, prefix: string): string {
  const lines = [STANDARD_HEADERS.join(',')];
  const countries = ['US', 'IN', 'AU', 'GB', 'CA'];
  for (let i = 1; i <= rowCount; i++) {
    const id = `${prefix}-${String(i).padStart(5, '0')}`;
    const name = `Customer ${i}`;
    const email = `customer.${prefix}.${i}@example.com`;
    const phone = `9190000${String(i).padStart(3, '0')}`;
    const country = countries[i % countries.length];
    lines.push(`${id},${name},${email},${phone},${country}`);
  }
  return lines.join('\n') + '\n';
}

export function buildMixedErrorCsv(prefix: string): string {
  return [
    STANDARD_HEADERS.join(','),
    `${prefix}-001,Alice Valid,alice.${prefix}@example.com,919876543210,US`,
    `${prefix}-002,Bob BadEmail,not-an-email,919876543211,IN`,
    `${prefix}-003,Carol ShortPhone,carol.${prefix}@example.com,12345,AU`,
    `${prefix}-004,Dave BadCountry,dave.${prefix}@example.com,919876543212,ZZ`,
    `${prefix}-005,,eve.${prefix}@example.com,919876543213,GB`,
    `${prefix}-001,Frank DupRef,frank.${prefix}@example.com,919876543214,CA`,
  ].join('\n') + '\n';
}

export function writeLargeCsvFile(
  filePath: string,
  rowCount: number,
  prefix: string,
  invalidEvery = 50
): void {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  const fd = fs.openSync(filePath, 'w');
  try {
    fs.writeSync(fd, STANDARD_HEADERS.join(',') + '\n');
    const countries = ['US', 'IN', 'AU', 'GB', 'CA'];
    const chunk: string[] = [];
    for (let i = 1; i <= rowCount; i++) {
      const id = `${prefix}-${String(i).padStart(6, '0')}`;
      const isBad = invalidEvery > 0 && i % invalidEvery === 0;
      const email = isBad
        ? `bad-email-${i}`
        : `perf.${prefix}.${i}@example.com`;
      const phone = `91${String(90000000 + (i % 9999999)).padStart(8, '0')}`;
      const country = countries[i % countries.length];
      chunk.push(`${id},Perf User ${i},${email},${phone},${country}`);
      if (chunk.length >= 5000) {
        fs.writeSync(fd, chunk.join('\n') + '\n');
        chunk.length = 0;
      }
    }
    if (chunk.length > 0) {
      fs.writeSync(fd, chunk.join('\n') + '\n');
    }
  } finally {
    fs.closeSync(fd);
  }
}

export function createPlaywrightFilePayload(
  name: string,
  content: string | Buffer,
  mimeType = 'text/csv'
) {
  return {
    name,
    mimeType,
    buffer: typeof content === 'string' ? Buffer.from(content, 'utf-8') : content,
  };
}
