import {
  Badge,
  Button,
  Card,
  Group,
  SimpleGrid,
  Stack,
  Table,
  Text,
  ThemeIcon,
  Title,
} from '@mantine/core';
import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  Clock,
  FileUp,
  History,
  Layers,
} from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { JobProgressBar } from '../components/common/JobProgressBar';
import {
  EmptyState,
  ErrorState,
  LoadingCardsSkeleton,
  LoadingTableSkeleton,
} from '../components/common/StateViews';
import { StatusBadge } from '../components/common/StatusBadge';
import { useImportHistoryQuery } from '../hooks/useImports';
import { parseApiError } from '../utils/error';
import { formatDateTime, formatNumber } from '../utils/format';

export function DashboardPage() {
  const navigate = useNavigate();

  const recentQuery = useImportHistoryQuery({ page: 0, size: 10 });
  const completedCountQuery = useImportHistoryQuery({
    status: 'COMPLETED',
    page: 0,
    size: 1,
  });
  const processingCountQuery = useImportHistoryQuery({
    status: 'PROCESSING',
    page: 0,
    size: 1,
  });
  const queuedCountQuery = useImportHistoryQuery({
    status: 'QUEUED',
    page: 0,
    size: 1,
  });
  const failedCountQuery = useImportHistoryQuery({
    status: 'FAILED',
    page: 0,
    size: 1,
  });

  const isLoadingCounts =
    recentQuery.isLoading ||
    completedCountQuery.isLoading ||
    processingCountQuery.isLoading ||
    queuedCountQuery.isLoading ||
    failedCountQuery.isLoading;

  const totalJobs = recentQuery.data?.totalElements ?? 0;
  const completedJobs = completedCountQuery.data?.totalElements ?? 0;
  const activeJobs =
    (processingCountQuery.data?.totalElements ?? 0) +
    (queuedCountQuery.data?.totalElements ?? 0);
  const failedJobs = failedCountQuery.data?.totalElements ?? 0;

  const recentJobs = recentQuery.data?.content ?? [];

  return (
    <Stack gap="lg">
      <Group justify="space-between" align="flex-end" wrap="wrap">
        <div>
          <Title order={2} fw={700}>
            Import Overview
          </Title>
          <Text size="sm" c="dimmed">
            Real-time status of bulk customer CSV imports and background workers.
          </Text>
        </div>

        <Group gap="xs">
          <Button
            variant="default"
            leftSection={<History size={15} />}
            onClick={() => navigate('/imports')}
          >
            View All Jobs
          </Button>
          <Button
            leftSection={<FileUp size={15} />}
            onClick={() => navigate('/imports/new')}
          >
            Start New Import
          </Button>
        </Group>
      </Group>

      {isLoadingCounts ? (
        <LoadingCardsSkeleton count={4} />
      ) : recentQuery.isError ? (
        <ErrorState
          message={parseApiError(recentQuery.error).message}
          onRetry={() => {
            void recentQuery.refetch();
          }}
        />
      ) : (
        <SimpleGrid cols={{ base: 1, xs: 2, md: 4 }} spacing="md">
          <Card p="lg">
            <Group justify="space-between" mb="xs">
              <Text size="xs" tt="uppercase" fw={600} c="dimmed">
                Total Import Jobs
              </Text>
              <ThemeIcon variant="light" color="slate" size="sm">
                <Layers size={14} />
              </ThemeIcon>
            </Group>
            <Text size="xl" fw={700} className="mono-text">
              {formatNumber(totalJobs)}
            </Text>
            <Text size="xs" c="dimmed" mt={4}>
              All tenant import runs
            </Text>
          </Card>

          <Card p="lg">
            <Group justify="space-between" mb="xs">
              <Text size="xs" tt="uppercase" fw={600} c="dimmed">
                Completed
              </Text>
              <ThemeIcon variant="light" color="green" size="sm">
                <CheckCircle2 size={14} />
              </ThemeIcon>
            </Group>
            <Text size="xl" fw={700} c="green.7" className="mono-text">
              {formatNumber(completedJobs)}
            </Text>
            <Text size="xs" c="dimmed" mt={4}>
              Finished processing
            </Text>
          </Card>

          <Card p="lg">
            <Group justify="space-between" mb="xs">
              <Text size="xs" tt="uppercase" fw={600} c="dimmed">
                Queued &amp; Processing
              </Text>
              <ThemeIcon variant="light" color="blue" size="sm">
                <Clock size={14} />
              </ThemeIcon>
            </Group>
            <Text size="xl" fw={700} c="blue.7" className="mono-text">
              {formatNumber(activeJobs)}
            </Text>
            <Text size="xs" c="dimmed" mt={4}>
              Auto-refreshes while active
            </Text>
          </Card>

          <Card
            p="lg"
            style={{ cursor: failedJobs > 0 ? 'pointer' : 'default' }}
            onClick={() => {
              if (failedJobs > 0) navigate('/imports/failed');
            }}
          >
            <Group justify="space-between" mb="xs">
              <Text size="xs" tt="uppercase" fw={600} c="dimmed">
                Failed Jobs
              </Text>
              <ThemeIcon variant="light" color="red" size="sm">
                <AlertTriangle size={14} />
              </ThemeIcon>
            </Group>
            <Text size="xl" fw={700} c="red.7" className="mono-text">
              {formatNumber(failedJobs)}
            </Text>
            <Text size="xs" c="dimmed" mt={4}>
              {failedJobs > 0 ? 'Click to review failures' : 'No failed jobs'}
            </Text>
          </Card>
        </SimpleGrid>
      )}

      <Card p="lg">
        <Group justify="space-between" mb="md" wrap="wrap">
          <div>
            <Title order={4} fw={600}>
              Recent Import Jobs
            </Title>
            <Text size="xs" c="dimmed">
              Latest 10 jobs. Running jobs update automatically.
            </Text>
          </div>
          <Button
            variant="subtle"
            size="xs"
            rightSection={<ArrowRight size={14} />}
            onClick={() => navigate('/imports')}
          >
            All import jobs
          </Button>
        </Group>

        {recentQuery.isLoading ? (
          <LoadingTableSkeleton rows={5} />
        ) : recentQuery.isError ? (
          <ErrorState
            message={parseApiError(recentQuery.error).message}
            onRetry={() => {
              void recentQuery.refetch();
            }}
          />
        ) : recentJobs.length === 0 ? (
          <EmptyState
            title="No import jobs yet"
            description="Upload a customer CSV file and select a column mapping to start your first bulk import."
            action={
              <Button
                leftSection={<FileUp size={15} />}
                onClick={() => navigate('/imports/new')}
              >
                Start First Import
              </Button>
            }
          />
        ) : (
          <Table.ScrollContainer minWidth={820}>
            <Table verticalSpacing="sm" highlightOnHover>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>Job ID</Table.Th>
                  <Table.Th>File Name</Table.Th>
                  <Table.Th>Mode</Table.Th>
                  <Table.Th>Status</Table.Th>
                  <Table.Th w={180}>Progress</Table.Th>
                  <Table.Th ta="right">Created</Table.Th>
                  <Table.Th ta="right">Failed</Table.Th>
                  <Table.Th>Created At</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {recentJobs.map((job) => (
                  <Table.Tr
                    key={job.jobId}
                    style={{ cursor: 'pointer' }}
                    onClick={() => navigate(`/imports/${job.jobId}`)}
                  >
                    <Table.Td>
                      <Text size="sm" fw={600} className="mono-text">
                        #{job.jobId}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Text size="sm" fw={500} lineClamp={1} maw={220}>
                        {job.originalFileName}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Badge
                        size="xs"
                        variant="outline"
                        color={job.dryRun ? 'amber' : 'blue'}
                      >
                        {job.dryRun ? 'Dry Run' : 'Live'}
                      </Badge>
                    </Table.Td>
                    <Table.Td>
                      <StatusBadge status={job.status} />
                    </Table.Td>
                    <Table.Td>
                      <JobProgressBar
                        processedRecords={job.processedRecords}
                        totalRecords={job.totalRecords}
                        status={job.status}
                      />
                    </Table.Td>
                    <Table.Td ta="right">
                      <Text size="sm" c="green.7" fw={500} className="mono-text">
                        {formatNumber(job.createdRecords)}
                      </Text>
                    </Table.Td>
                    <Table.Td ta="right">
                      <Text
                        size="sm"
                        c={job.failedRecords > 0 ? 'red.7' : 'dimmed'}
                        fw={job.failedRecords > 0 ? 600 : 400}
                        className="mono-text"
                      >
                        {formatNumber(job.failedRecords)}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Text size="xs" c="dimmed">
                        {formatDateTime(job.createdAt)}
                      </Text>
                    </Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        )}
      </Card>
    </Stack>
  );
}
