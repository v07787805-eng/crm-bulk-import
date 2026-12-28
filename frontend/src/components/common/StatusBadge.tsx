import { Badge } from '@mantine/core';
import type { ImportStatus } from '../../types/api';

interface StatusBadgeProps {
  status: ImportStatus;
  size?: 'xs' | 'sm' | 'md';
}

const STATUS_CONFIG: Record<
  ImportStatus,
  { color: string; label: string }
> = {
  QUEUED: { color: 'gray', label: 'Queued' },
  PROCESSING: { color: 'blue', label: 'Processing' },
  COMPLETED: { color: 'green', label: 'Completed' },
  FAILED: { color: 'red', label: 'Failed' },
  CANCELLED: { color: 'orange', label: 'Cancelled' },
};

export function StatusBadge({ status, size = 'sm' }: StatusBadgeProps) {
  const config = STATUS_CONFIG[status] ?? { color: 'gray', label: status };

  return (
    <Badge
      color={config.color}
      variant="light"
      size={size}
      radius="sm"
      leftSection={
        status === 'PROCESSING' ? (
          <span className="processing-dot" aria-hidden="true" />
        ) : undefined
      }
    >
      {config.label}
    </Badge>
  );
}
