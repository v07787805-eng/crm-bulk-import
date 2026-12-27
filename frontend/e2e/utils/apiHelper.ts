import crypto from 'node:crypto';

export const API_BASE_URL = process.env.E2E_API_URL ?? 'http://localhost:8081';

export interface TenantSession {
  tenantId: number;
  userId: number;
  name: string;
  email: string;
  password: string;
  accessToken: string;
  role: string;
}

export interface MappingRecord {
  id: number;
  name: string;
  version: number;
  mappingRules: string;
}

export interface CreateImportResult {
  jobId: number;
  status: string;
  dryRun: boolean;
}

export interface ImportJobDetails {
  jobId: number;
  originalFileName: string;
  status: 'QUEUED' | 'PROCESSING' | 'COMPLETED' | 'FAILED';
  dryRun: boolean;
  totalRecords: number;
  processedRecords: number;
  createdRecords: number;
  failedRecords: number;
  failureReason: string | null;
  attemptCount: number;
}

export async function registerAndLoginTenant(
  prefix = 'e2e'
): Promise<TenantSession> {
  const unique = `${Date.now()}_${crypto.randomUUID().slice(0, 8)}`;
  const email = `${prefix}_${unique}@example.com`;
  const password = `E2ePass_${unique}!`;
  const name = `QA User ${unique}`;
  const tenantName = `QA Tenant ${unique}`;

  const regRes = await fetch(`${API_BASE_URL}/api/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, email, password, tenantName }),
  });

  if (!regRes.ok) {
    throw new Error(
      `Failed to register tenant: ${regRes.status} ${await regRes.text()}`
    );
  }

  const regData = (await regRes.json()) as {
    userId: number;
    tenantId: number;
    role: string;
  };

  const loginRes = await fetch(`${API_BASE_URL}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      email,
      password,
      tenantId: String(regData.tenantId),
    }),
  });

  if (!loginRes.ok) {
    throw new Error(
      `Failed to login tenant: ${loginRes.status} ${await loginRes.text()}`
    );
  }

  const loginData = (await loginRes.json()) as {
    accessToken: string;
    userId: number;
    tenantId: number;
    name: string;
    email: string;
    role: string;
  };

  return {
    tenantId: loginData.tenantId,
    userId: loginData.userId,
    name: loginData.name,
    email: loginData.email,
    password,
    accessToken: loginData.accessToken,
    role: loginData.role,
  };
}

export async function createMappingViaApi(
  accessToken: string,
  name: string,
  rules: Record<string, string> = {
    external_ref: 'Customer ID',
    full_name: 'Name',
    email: 'Email',
    phone: 'Phone',
    country_code: 'Country',
  }
): Promise<MappingRecord> {
  const res = await fetch(`${API_BASE_URL}/api/mappings`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${accessToken}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({
      name,
      mappingRules: JSON.stringify(rules),
    }),
  });

  if (!res.ok) {
    throw new Error(`Failed to create mapping: ${res.status} ${await res.text()}`);
  }
  return (await res.json()) as MappingRecord;
}

export async function submitImportViaApi(
  accessToken: string,
  csvContent: string,
  fileName: string,
  mappingId: number,
  dryRun: boolean,
  idempotencyKey = `e2e-${crypto.randomUUID()}`
): Promise<CreateImportResult> {
  const formData = new FormData();
  formData.append('file', new Blob([csvContent], { type: 'text/csv' }), fileName);
  formData.append(
    'request',
    new Blob([JSON.stringify({ mappingId, dryRun })], { type: 'application/json' })
  );

  const res = await fetch(`${API_BASE_URL}/api/imports`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${accessToken}`,
      'Idempotency-Key': idempotencyKey,
    },
    body: formData,
  });

  if (!res.ok) {
    throw new Error(`Failed to submit import: ${res.status} ${await res.text()}`);
  }
  return (await res.json()) as CreateImportResult;
}

export async function waitForJobTerminalViaApi(
  accessToken: string,
  jobId: number,
  timeoutMs = 30_000
): Promise<ImportJobDetails> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const res = await fetch(`${API_BASE_URL}/api/imports/${jobId}`, {
      headers: { Authorization: `Bearer ${accessToken}` },
    });
    if (!res.ok) {
      throw new Error(`Failed to poll job ${jobId}: ${res.status}`);
    }
    const details = (await res.json()) as ImportJobDetails;
    if (details.status === 'COMPLETED' || details.status === 'FAILED') {
      return details;
    }
    await new Promise((r) => setTimeout(r, 750));
  }
  throw new Error(`Timed out waiting for job ${jobId} to reach terminal status`);
}
