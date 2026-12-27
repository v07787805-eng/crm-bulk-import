import {
  Alert,
  Button,
  Card,
  Group,
  Pagination,
  Stack,
  Table,
  Text,
  Title,
} from '@mantine/core';
import { CheckCircle2, Eye, Info } from 'lucide-react';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  EmptyState,
  ErrorState,
  LoadingTableSkeleton,
} from '../components/common/StateViews';
import { StatusBadge } from '../components/common/StatusBadge';
import { useImportHistoryQuery } from '../hooks/useImports';
import { parseApiError } from '../utils/error';
import { formatDateTime, formatNumber } from '../utils/format';

export function FailedImportsPage() {
  const navigate = useNavigate();
  const [page, setPage] = useState(1);

  const query = useImportHistoryQuery({
    status: 'FAILED',
    page: page - 1,
    size: 20,
  });

  const jobs = query.data?.content ?? [];
  const totalPages = query.data?.totalPages ?? 0;

  return (
    <Stack gap="lg">
      <div>
        <Title order={2} fw={700}>
          Failed Imports
        </Title>
        <Text size="sm" c="dimmed">
          Jobs that terminated in FAILED status after exhausting retries or encountering permanent errors.
        </Text>
      </div>

      <Alert color="blue" variant="light" icon={<Info size={16} />}>
        Retry scheduling is managed automatically by the backend worker (up to 5 attempts with exponential backoff: 30s, 60s, 120s, 240s, capped at 900s). Open any job below to inspect its failure reason and row-level errors.
      </Alert>

      {query.isLoading ? (
        <LoadingTableSkeleton rows={6} />
      ) : query.isError ? (
        <ErrorState
          message={parseApiError(query.error).message}
          onRetry={() => {
            void query.refetch();
          }}
        />
      ) : jobs.length === 0 ? (
        <EmptyState
          icon={<CheckCircle2 size={24} color="#16a34a" />}
          title="No failed import jobs"
          description="All import jobs for this tenant have either completed or are still in progress."
        />
      ) : (
        <Card p="md">
          <Table.ScrollContainer minWidth={760}>
            <Table verticalSpacing="sm" highlightOnHover>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>Job ID</Table.Th>
                  <Table.Th>File Name</Table.Th>
                  <Table.Th>Status</Table.Th>
                  <Table.Th ta="right">Processed / Total</Table.Th>
                  <Table.Th ta="right">Failed Rows</Table.Th>
                  <Table.Th>Created At</Table.Th>
                  <Table.Th>Failed At</Table.Th>
                  <Table.Th ta="right">Inspect</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {jobs.map((job) => (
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
                      <Text size="sm" fw={500} lineClamp={1} maw={240}>
                        {job.originalFileName}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <StatusBadge status={job.status} />
                    </Table.Td>
                    <Table.Td ta="right">
                      <Text size="sm" className="mono-text">
                        {formatNumber(job.processedRecords)} /{' '}
                        {formatNumber(job.totalRecords)}
                      </Text>
                    </Table.Td>
                    <Table.Td ta="right">
                      <Text size="sm" c="red.7" fw={600} className="mono-text">
                        {formatNumber(job.failedRecords)}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Text size="xs" c="dimmed">
                        {formatDateTime(job.createdAt)}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Text size="xs" c="dimmed">
                        {formatDateTime(job.completedAt)}
                      </Text>
                    </Table.Td>
                    <Table.Td ta="right">
                      <Button
                        size="xs"
                        variant="light"
                        color="red"
                        leftSection={<Eye size={14} />}
                        onClick={(e) => {
                          e.stopPropagation();
                          navigate(`/imports/${job.jobId}`);
                        }}
                      >
                        Failure Details
                      </Button>
                    </Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>

          {totalPages > 1 && (
            <Group justify="flex-end" mt="md">
              <Pagination
                total={totalPages}
                value={page}
                onChange={setPage}
                size="sm"
              />
            </Group>
          )}
        </Card>
      )}
    </Stack>
  );
}
