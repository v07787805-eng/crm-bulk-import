import { Alert, Button, Card, Center, Group, Skeleton, Stack, Text, ThemeIcon, Title } from '@mantine/core';
import { AlertCircle, Inbox, RefreshCw } from 'lucide-react';
import type { ReactNode } from 'react';

export function LoadingCardsSkeleton({ count = 4 }: { count?: number }) {
  return (
    <div
      style={{
        display: 'grid',
        gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))',
        gap: '16px',
      }}
    >
      {Array.from({ length: count }).map((_, idx) => (
        <Card key={idx} p="lg">
          <Skeleton height={14} width="45%" mb="sm" />
          <Skeleton height={28} width="60%" mb="xs" />
          <Skeleton height={12} width="35%" />
        </Card>
      ))}
    </div>
  );
}

export function LoadingTableSkeleton({ rows = 6 }: { rows?: number }) {
  return (
    <Card p="md">
      <Stack gap="sm">
        <Skeleton height={34} radius="sm" />
        {Array.from({ length: rows }).map((_, idx) => (
          <Skeleton key={idx} height={42} radius="sm" />
        ))}
      </Stack>
    </Card>
  );
}

interface ErrorStateProps {
  title?: string;
  message: string;
  onRetry?: () => void;
}

export function ErrorState({
  title = 'Unable to load data',
  message,
  onRetry,
}: ErrorStateProps) {
  return (
    <Alert
      color="red"
      variant="light"
      radius="md"
      icon={<AlertCircle size={18} />}
      title={title}
    >
      <Stack gap="sm">
        <Text size="sm">{message}</Text>
        {onRetry && (
          <Group>
            <Button
              size="xs"
              variant="outline"
              color="red"
              leftSection={<RefreshCw size={14} />}
              onClick={onRetry}
            >
              Try again
            </Button>
          </Group>
        )}
      </Stack>
    </Alert>
  );
}

interface EmptyStateProps {
  icon?: ReactNode;
  title: string;
  description: string;
  action?: ReactNode;
}

export function EmptyState({
  icon,
  title,
  description,
  action,
}: EmptyStateProps) {
  return (
    <Card p="xl">
      <Center py="lg">
        <Stack align="center" gap="sm" maw={420} ta="center">
          <ThemeIcon size={48} radius="xl" variant="light" color="gray">
            {icon ?? <Inbox size={24} />}
          </ThemeIcon>
          <Title order={4} fw={600}>
            {title}
          </Title>
          <Text size="sm" c="dimmed">
            {description}
          </Text>
          {action && <Group mt="xs">{action}</Group>}
        </Stack>
      </Center>
    </Card>
  );
}
