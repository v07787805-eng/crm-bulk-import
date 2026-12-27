export type ImportStatus =
  | 'QUEUED'
  | 'PROCESSING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED';

export interface ApiErrorResponse {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  path: string;
  fieldErrors: Record<string, string>;
}

export interface SpringPage<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  size: number;
  number: number;
  first: boolean;
  last: boolean;
  empty: boolean;
  numberOfElements: number;
}

export interface RegisterRequest {
  name: string;
  email: string;
  password: string;
  tenantName: string;
}

export interface RegisterResponse {
  userId: number;
  tenantId: number;
  name: string;
  email: string;
  role: string;
  message: string;
}

export interface LoginRequest {
  email: string;
  password: string;
  tenantId: string;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  userId: number;
  tenantId: number;
  name: string;
  email: string;
  role: string;
}

export interface CreateImportRequest {
  mappingId: number;
  dryRun: boolean;
}

export interface CreateImportResponse {
  jobId: number;
  status: ImportStatus;
  dryRun: boolean;
}

export interface CancelImportRequest {
  reason?: string;
}

export interface ImportHistoryResponse {
  jobId: number;
  originalFileName: string;
  status: ImportStatus;
  dryRun: boolean;
  cancelRequested?: boolean;
  totalRecords: number;
  processedRecords: number;
  createdRecords: number;
  failedRecords: number;
  unprocessedRecords?: number;
  createdAt: string;
  completedAt: string | null;
  cancelledAt?: string | null;
}

export interface ImportJobDetailsResponse {
  jobId: number;
  originalFileName: string;
  status: ImportStatus;
  dryRun: boolean;
  cancelRequested?: boolean;
  totalRecords: number;
  processedRecords: number;
  createdRecords: number;
  failedRecords: number;
  unprocessedRecords?: number;
  failureReason: string | null;
  attemptCount: number;
  createdAt: string;
  startedAt: string | null;
  completedAt: string | null;
  cancelledAt?: string | null;
  cancelledBy?: number | null;
  cancellationReason?: string | null;
}

export interface ImportErrorResponse {
  errorId: number;
  recordNumber: number;
  columnName: string | null;
  rejectedValue: string | null;
  errorMessage: string;
  createdAt: string;
}

export interface MappingResponse {
  id: number;
  name: string;
  version: number;
  mappingRules: string;
  createdAt: string;
  updatedAt: string;
}

export interface CreateMappingRequest {
  name: string;
  mappingRules: string;
}

export interface UpdateMappingRequest {
  name: string;
  mappingRules: string;
}

export type CrmFieldKey =
  | 'external_ref'
  | 'full_name'
  | 'email'
  | 'phone'
  | 'country_code';

export interface CrmFieldDefinition {
  key: CrmFieldKey;
  label: string;
  description: string;
  requiredInRow: boolean;
  requiredInMapping: boolean;
  validationHint: string;
}

export const CRM_FIELDS: readonly CrmFieldDefinition[] = [
  {
    key: 'external_ref',
    label: 'External Reference',
    description: 'Unique customer identifier from source CRM',
    requiredInRow: true,
    requiredInMapping: true,
    validationHint: 'Required, unique per file and tenant (max 100 chars)',
  },
  {
    key: 'full_name',
    label: 'Full Name',
    description: 'Customer display name',
    requiredInRow: true,
    requiredInMapping: true,
    validationHint: 'Required (max 200 chars)',
  },
  {
    key: 'email',
    label: 'Email Address',
    description: 'Primary contact email',
    requiredInRow: true,
    requiredInMapping: true,
    validationHint: 'Required, valid email format',
  },
  {
    key: 'phone',
    label: 'Phone Number',
    description: 'Contact phone digits',
    requiredInRow: false,
    requiredInMapping: true,
    validationHint: 'Optional value; 7 to 15 digits only when provided',
  },
  {
    key: 'country_code',
    label: 'Country Code',
    description: 'ISO 3166-1 alpha-2 country code',
    requiredInRow: false,
    requiredInMapping: true,
    validationHint: 'Optional value; 2-letter ISO code (e.g., US, IN, AU)',
  },
] as const;

export interface ImportHistoryFilters {
  status?: ImportStatus;
  fromDate?: string;
  toDate?: string;
  page?: number;
  size?: number;
}
