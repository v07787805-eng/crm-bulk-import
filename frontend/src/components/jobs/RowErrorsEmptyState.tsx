import { AlertTriangle, CheckCircle2 } from 'lucide-react';
import type { ImportStatus } from '../../types/api';
import { EmptyState } from '../common/StateViews';

interface RowErrorsEmptyStateProps {
  status: ImportStatus;
}

export function RowErrorsEmptyState({ status }: RowErrorsEmptyStateProps) {
  if (status === 'FAILED') {
    return (
      <EmptyState
        icon={<AlertTriangle size={24} color="#dc2626" />}
        title="No row-level validation errors"
        description="This job failed during processing. No row-level validation errors were recorded."
      />
    );
  }

  const isProcessing = status === 'QUEUED' || status === 'PROCESSING';

  return (
    <EmptyState
      icon={<CheckCircle2 size={24} color={isProcessing ? '#2563eb' : '#16a34a'} />}
      title="No row-level errors"
      description={
        isProcessing
          ? 'No validation errors recorded so far while processing.'
          : 'Every row in this import passed validation without errors.'
      }
    />
  );
}
