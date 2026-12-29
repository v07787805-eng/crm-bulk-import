import {
  Badge,
  Button,
  Card,
  Group,
  Pagination,
  Select,
  Stack,
  Table,
  Text,
  TextInput,
  Title,
} from '@mantine/core';
import { Eye, FileUp, FilterX } from 'lucide-react';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { JobProgressBar } from '../components/common/JobProgressBar';
import {
  EmptyState,
  ErrorState,
  LoadingTableSkeleton,
} from '../components/common/StateViews';
import { StatusBadge } from '../components/common/StatusBadge';
import { useImportHistoryQuery } from '../hooks/useImports';
import type { ImportStatus } from '../types/api';
import { parseApiError } from '../utils/error';
import { formatDateTime, formatNumber } from '../utils/format';

export function ImportJobsPage() {
  const navigate = useNavigate();

  const [status, setStatus] = useState<string | null>(null);
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState<string>('20');

  const query = useImportHistoryQuery({
    status: (status as ImportStatus) || undefined,
    fromDate: fromDate ? `${fromDate}T00:00:00` : undefined,
    toDate: toDate ? `${toDate}T23:59:59` : undefined,
    page: page - 1,
    size: Number(pageSize),
  });

  const handleResetFilters = () => {
    setStatus(null);
    setFromDate('');
    setToDate('');
    setPage(1);
  };

  const hasFilters = Boolean(status || fromDate || toDate);
  const jobs = query.data?.content ?? [];
  const totalPages = query.data?.totalPages ?? 0;
  const totalElements = query.data?.totalElements ?? 0;

  return (
    <Stack gap="lg">
      <Group justify="space-between" align="flex-end" wrap="wrap">
        <div>
          <Title order={2} fw={700}>
            Import Jobs
          </Title>
          <Text size="sm" c="dimmed">
            Server-paginated history of all bulk CSV import jobs.
          </Text>
        </div>

        <Button
          leftSection={<FileUp size={15} />}
          onClick={() => navigate('/imports/new')}
        >
          New Import
        </Button>
      </Group>

      <Card p="md">
        <Group align="flex-end" gap="sm" wrap="wrap">
          <Select
            label="Status"
            placeholder="All statuses"
            clearable
            value={status}
            onChange={(val) => {
              setStatus(val);
              setPage(1);
            }}
            data={[
              { value: 'QUEUED', label: 'Queued' },
              { value: 'PROCESSING', label: 'Processing' },
              { value: 'COMPLETED', label: 'Completed' },
              { value: 'FAILED', label: 'Failed' },
              { value: 'CANCELLED', label: 'Cancelled' },
            ]}
            w={170}
          />

          <TextInput
            label="From Date"
            type="date"
            value={fromDate}
            onChange={(e) => {
              setFromDate(e.currentTarget.value);
              setPage(1);
            }}
            w={170}
          />

          <TextInput
            label="To Date"
            type="date"
            value={toDate}
            onChange={(e) => {
              setToDate(e.currentTarget.value);
              setPage(1);
            }}
            w={170}
          />

          <Select
            label="Rows per page"
            value={pageSize}
            onChange={(val) => {
              if (val) {
                setPageSize(val);
                setPage(1);
              }
            }}
            data={['10', '20', '50', '100']}
            w={120}
          />

          {hasFilters && (
            <Button
              variant="subtle"
              color="gray"
              leftSection={<FilterX size={15} />}
              onClick={handleResetFilters}
            >
              Clear filters
            </Button>
          )}
        </Group>
      </Card>

      {query.isLoading ? (
        <LoadingTableSkeleton rows={8} />
      ) : query.isError ? (
        <ErrorState
          message={parseApiError(query.error).message}
          onRetry={() => {
            void query.refetch();
          }}
        />
      ) : jobs.length === 0 ? (
        <EmptyState
          title={hasFilters ? 'No matching import jobs' : 'No import jobs found'}
          description={
            hasFilters
              ? 'Try adjusting or clearing your status and date filters.'
              : 'Upload a CSV file to create your first import job.'
          }
          action={
            hasFilters ? (
              <Button variant="default" onClick={handleResetFilters}>
                Clear filters
              </Button>
            ) : (
              <Button
                leftSection={<FileUp size={15} />}
                onClick={() => navigate('/imports/new')}
              >
                Start Import
              </Button>
            )
          }
        />
      ) : (
        <Card p="md">
          <Group justify="space-between" mb="sm">
            <Text size="xs" c="dimmed">
              Showing {jobs.length} of {formatNumber(totalElements)} jobs
            </Text>
          </Group>

          <Table.ScrollContainer minWidth={920}>
            <Table verticalSpacing="sm" highlightOnHover>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>Job ID</Table.Th>
                  <Table.Th>File Name</Table.Th>
                  <Table.Th>Mode</Table.Th>
                  <Table.Th>Status</Table.Th>
                  <Table.Th w={170}>Progress</Table.Th>
                  <Table.Th ta="right">Created</Table.Th>
                  <Table.Th ta="right">Failed</Table.Th>
                  <Table.Th>Created At</Table.Th>
                  <Table.Th>Completed At</Table.Th>
                  <Table.Th ta="right">Actions</Table.Th>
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
                    <Table.Td>
                      <Text size="xs" c="dimmed">
                        {formatDateTime(job.completedAt)}
                      </Text>
                    </Table.Td>
                    <Table.Td ta="right">
                      <Button
                        size="xs"
                        variant="subtle"
                        leftSection={<Eye size={14} />}
                        onClick={(e) => {
                          e.stopPropagation();
                          navigate(`/imports/${job.jobId}`);
                        }}
                      >
                        Details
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
