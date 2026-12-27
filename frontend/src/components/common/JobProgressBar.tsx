import { Group, Progress, Stack, Text } from '@mantine/core';
import type { ImportStatus } from '../../types/api';
import { calculateProgress, formatNumber } from '../../utils/format';

interface JobProgressBarProps {
  processedRecords: number;
  totalRecords: number;
  status: ImportStatus;
  compact?: boolean;
}

export function JobProgressBar({
  processedRecords,
  totalRecords,
  status,
  compact = false,
}: JobProgressBarProps) {
  const percent = calculateProgress(processedRecords, totalRecords, status);
  const color =
    status === 'FAILED'
      ? 'red'
      : status === 'CANCELLED'
        ? 'orange'
        : status === 'COMPLETED'
          ? 'green'
          : 'blue';

  return (
    <Stack gap={4} w="100%">
      <Group justify="space-between" gap="xs" wrap="nowrap">
        <Text size="xs" fw={500} className="mono-text">
          {percent}%
        </Text>
        {!compact && (
          <Text size="xs" c="dimmed" className="mono-text">
            {formatNumber(processedRecords)} / {formatNumber(totalRecords)}
          </Text>
        )}
      </Group>
      <Progress
        value={percent}
        color={color}
        size={compact ? 'xs' : 'sm'}
        animated={status === 'PROCESSING'}
        radius="xl"
      />
    </Stack>
  );
}
