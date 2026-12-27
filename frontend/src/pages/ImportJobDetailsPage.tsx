import {
  Alert,
  Badge,
  Button,
  Card,
  Code,
  Group,
  Modal,
  Pagination,
  SimpleGrid,
  Stack,
  Table,
  Text,
  TextInput,
  Title,
} from '@mantine/core';
import { notifications } from '@mantine/notifications';
import { useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowLeft,
  Ban,
  Download,
  RefreshCw,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { importApi } from '../api/importApi';
import { JobProgressBar } from '../components/common/JobProgressBar';
import {
  ErrorState,
  LoadingCardsSkeleton,
  LoadingTableSkeleton,
} from '../components/common/StateViews';
import { StatusBadge } from '../components/common/StatusBadge';
import { RowErrorsEmptyState } from '../components/jobs/RowErrorsEmptyState';
import {
  importKeys,
  isNonTerminalStatus,
  useCancelImportMutation,
  useImportErrorsQuery,
  useImportJobDetailsQuery,
} from '../hooks/useImports';
import { parseApiError } from '../utils/error';
import {
  formatDateTime,
  formatNumber,
  formatRelativeDuration,
  getEffectiveCreatedCount,
} from '../utils/format';

export function ImportJobDetailsPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const jobId = Number(id);

  const [errorPage, setErrorPage] = useState(1);
  const [downloading, setDownloading] = useState(false);
  const [cancelModalOpen, setCancelModalOpen] = useState(false);
  const [cancelReason, setCancelReason] = useState('');

  const jobQuery = useImportJobDetailsQuery(jobId);
  const cancelMutation = useCancelImportMutation();
  const queryClient = useQueryClient();
  const isJobActive = isNonTerminalStatus(jobQuery.data?.status);
  const errorsQuery = useImportErrorsQuery(jobId, errorPage - 1, 20, isJobActive);

  const prevStatusRef = useRef(jobQuery.data?.status);
  useEffect(() => {
    const prev = prevStatusRef.current;
    const curr = jobQuery.data?.status;
    if (prev && curr && isNonTerminalStatus(prev) && !isNonTerminalStatus(curr)) {
      void queryClient.invalidateQueries({
        queryKey: importKeys.errors(jobId, errorPage - 1, 20),
      });
    }
    prevStatusRef.current = curr;
  }, [jobQuery.data?.status, jobId, errorPage, queryClient]);

  const handleDownloadCsv = async () => {
    setDownloading(true);
    try {
      await importApi.downloadImportErrorsCsv(jobId);
      notifications.show({
        color: 'green',
        title: 'Error report downloaded',
        message: `Saved import-${jobId}-errors.csv`,
      });
    } catch (err) {
      notifications.show({
        color: 'red',
        title: 'Download failed',
        message: parseApiError(err).message,
      });
    } finally {
      setDownloading(false);
    }
  };

  const handleConfirmCancel = async () => {
    try {
      const updated = await cancelMutation.mutateAsync({
        jobId,
        reason: cancelReason.trim() || undefined,
      });
      setCancelModalOpen(false);
      setCancelReason('');
      notifications.show({
        color: 'orange',
        title:
          updated.status === 'CANCELLED'
            ? 'Import cancelled'
            : 'Cancellation requested',
        message:
          updated.status === 'CANCELLED'
            ? 'The import job was cancelled. Any committed records were retained.'
            : 'Cancellation requested. The active batch will finish safely and stop before the next batch.',
      });
    } catch (err) {
      notifications.show({
        color: 'red',
        title: 'Cancellation failed',
        message: parseApiError(err).message,
      });
    }
  };

  if (!Number.isFinite(jobId) || jobId <= 0) {
    return (
      <ErrorState
        title="Invalid Job ID"
        message="The requested import job ID is invalid."
        onRetry={() => navigate('/imports')}
      />
    );
  }

  if (jobQuery.isLoading) {
    return (
      <Stack gap="lg">
        <LoadingCardsSkeleton count={4} />
        <LoadingTableSkeleton rows={5} />
      </Stack>
    );
  }

  if (jobQuery.isError) {
    return (
      <Stack gap="md">
        <Group>
          <Button
            variant="subtle"
            leftSection={<ArrowLeft size={15} />}
            onClick={() => navigate('/imports')}
          >
            Back to Import Jobs
          </Button>
        </Group>
        <ErrorState
          title="Could not load import job"
          message={parseApiError(jobQuery.error).message}
          onRetry={() => {
            void jobQuery.refetch();
          }}
        />
      </Stack>
    );
  }

  const job = jobQuery.data;
  if (!job) return null;

  const isPolling = isNonTerminalStatus(job.status);
  const canCancel = isNonTerminalStatus(job.status);
  const unprocessedRecords =
    job.unprocessedRecords ?? Math.max(0, job.totalRecords - job.processedRecords);
  const rowErrors = errorsQuery.data?.content ?? [];
  const totalErrorPages = errorsQuery.data?.totalPages ?? 0;
  const totalErrors = errorsQuery.data?.totalElements ?? 0;

  return (
    <Stack gap="lg">
      <Group justify="space-between" align="flex-start" wrap="wrap">
        <Stack gap={4}>
          <Group gap="xs">
            <Button
              variant="subtle"
              size="xs"
              px={4}
              leftSection={<ArrowLeft size={14} />}
              onClick={() => navigate('/imports')}
            >
              Import Jobs
            </Button>
          </Group>
          <Group gap="sm" align="center" wrap="wrap">
            <Title order={2} fw={700} className="mono-text">
              Job #{job.jobId}
            </Title>
            <StatusBadge status={job.status} size="md" />
            <Badge
              variant="outline"
              color={job.dryRun ? 'orange' : 'blue'}
              size="sm"
            >
              {job.dryRun ? 'Dry Run (No DB Writes)' : 'Live Import'}
            </Badge>
            {isPolling && (
              <Badge
                variant="light"
                color="blue"
                size="md"
                radius="sm"
                leftSection={<RefreshCw size={12} className="spin-icon" />}
              >
                Live polling
              </Badge>
            )}
          </Group>
          <Text size="sm" c="dimmed">
            File: <Text span fw={500} c="dark">{job.originalFileName}</Text>
          </Text>
        </Stack>

        <Group gap="xs">
          {canCancel && (
            <Button
              variant="light"
              color="red"
              size="xs"
              leftSection={<Ban size={14} />}
              loading={cancelMutation.isPending}
              disabled={cancelMutation.isPending || Boolean(job.cancelRequested)}
              onClick={() => setCancelModalOpen(true)}
            >
              {job.cancelRequested ? 'Cancelling...' : 'Cancel Import'}
            </Button>
          )}
          <Button
            variant="default"
            size="xs"
            leftSection={<RefreshCw size={14} />}
            onClick={() => {
              void jobQuery.refetch();
              void errorsQuery.refetch();
            }}
          >
            Refresh
          </Button>
        </Group>
      </Group>

      {job.status === 'CANCELLED' && (
        <Alert
          color="orange"
          variant="light"
          icon={<Ban size={18} />}
          title="Import Cancelled (Partial Commit Retained)"
        >
          <Text size="sm">
            Previously committed records ({formatNumber(job.createdRecords)} created) were retained in the database. Remaining {formatNumber(unprocessedRecords)} unprocessed record(s) were skipped.
          </Text>
          {(job.cancellationReason || job.cancelledAt) && (
            <Text size="xs" c="dimmed" mt={4}>
              {job.cancellationReason ? `Reason: ${job.cancellationReason}` : ''}
              {job.cancellationReason && job.cancelledAt ? ' · ' : ''}
              {job.cancelledAt ? `Cancelled at ${formatDateTime(job.cancelledAt)}` : ''}
            </Text>
          )}
        </Alert>
      )}

      {job.cancelRequested && job.status === 'PROCESSING' && (
        <Alert
          color="orange"
          variant="light"
          icon={<Ban size={18} />}
          title="Cancellation Requested"
        >
          <Text size="sm">
            Stopping at the next batch boundary. The currently executing batch will commit safely, and previously committed records will be retained.
          </Text>
        </Alert>
      )}

      {job.failureReason && (
        <Alert
          color="red"
          variant="light"
          icon={<AlertTriangle size={18} />}
          title="Job Failure Reason"
        >
          <Text size="sm">{job.failureReason}</Text>
          <Text size="xs" c="dimmed" mt={4}>
            Attempt {job.attemptCount} of 5 · Retries are scheduled automatically by the backend with exponential backoff (30s–900s) for retryable errors.
          </Text>
        </Alert>
      )}

      <Card p="lg">
        <Stack gap="sm">
          <Group justify="space-between">
            <Text size="sm" fw={600}>
              Processing Progress
            </Text>
            <Text size="xs" c="dimmed">
              Duration: {formatRelativeDuration(job.startedAt, job.completedAt)}
            </Text>
          </Group>
          <JobProgressBar
            processedRecords={job.processedRecords}
            totalRecords={job.totalRecords}
            status={job.status}
          />
        </Stack>
      </Card>

      <SimpleGrid cols={{ base: 2, sm: 5 }} spacing="md">
        <Card p="md">
          <Text size="xs" tt="uppercase" fw={600} c="dimmed">
            Total Records
          </Text>
          <Text size="xl" fw={700} className="mono-text" mt={4}>
            {formatNumber(job.totalRecords)}
          </Text>
        </Card>

        <Card p="md">
          <Text size="xs" tt="uppercase" fw={600} c="dimmed">
            Processed
          </Text>
          <Text size="xl" fw={700} className="mono-text" mt={4}>
            {formatNumber(job.processedRecords)}
          </Text>
        </Card>

        <Card p="md">
          <Text size="xs" tt="uppercase" fw={600} c="dimmed">
            {job.dryRun ? 'Valid (Simulated)' : 'Created'}
          </Text>
          <Text size="xl" fw={700} c="green.7" className="mono-text" mt={4}>
            {formatNumber(getEffectiveCreatedCount(job))}
          </Text>
        </Card>

        <Card p="md">
          <Text size="xs" tt="uppercase" fw={600} c="dimmed">
            Failed Rows
          </Text>
          <Text
            size="xl"
            fw={700}
            c={job.failedRecords > 0 ? 'red.7' : 'dimmed'}
            className="mono-text"
            mt={4}
          >
            {formatNumber(job.failedRecords)}
          </Text>
        </Card>

        <Card p="md">
          <Text size="xs" tt="uppercase" fw={600} c="dimmed">
            Unprocessed
          </Text>
          <Text
            size="xl"
            fw={700}
            c={unprocessedRecords > 0 ? 'orange.7' : 'dimmed'}
            className="mono-text"
            mt={4}
          >
            {formatNumber(unprocessedRecords)}
          </Text>
        </Card>
      </SimpleGrid>

      <Card p="lg">
        <Title order={5} fw={600} mb="sm">
          Execution Metadata
        </Title>
        <SimpleGrid cols={{ base: 1, sm: 2, md: 5 }} spacing="md">
          <div>
            <Text size="xs" c="dimmed">
              Attempt Count
            </Text>
            <Text size="sm" fw={600} className="mono-text">
              {job.attemptCount} / 5
            </Text>
          </div>
          <div>
            <Text size="xs" c="dimmed">
              Created At
            </Text>
            <Text size="sm" fw={500}>
              {formatDateTime(job.createdAt)}
            </Text>
          </div>
          <div>
            <Text size="xs" c="dimmed">
              Started At
            </Text>
            <Text size="sm" fw={500}>
              {formatDateTime(job.startedAt)}
            </Text>
          </div>
          <div>
            <Text size="xs" c="dimmed">
              Completed At
            </Text>
            <Text size="sm" fw={500}>
              {formatDateTime(job.completedAt)}
            </Text>
          </div>
          <div>
            <Text size="xs" c="dimmed">
              Cancelled At
            </Text>
            <Text size="sm" fw={500}>
              {formatDateTime(job.cancelledAt)}
            </Text>
          </div>
        </SimpleGrid>
      </Card>

      <Card p="lg">
        <Group justify="space-between" mb="md" wrap="wrap">
          <div>
            <Title order={4} fw={600}>
              Row-Level Validation Errors
            </Title>
            <Text size="xs" c="dimmed">
              {formatNumber(totalErrors)} recorded row error(s) for this job.
            </Text>
          </div>

          <Button
            variant="default"
            size="xs"
            leftSection={<Download size={14} />}
            loading={downloading}
            disabled={totalErrors === 0}
            onClick={handleDownloadCsv}
          >
            Download Error CSV
          </Button>
        </Group>

        {errorsQuery.isLoading ? (
          <LoadingTableSkeleton rows={5} />
        ) : errorsQuery.isError ? (
          <ErrorState
            message={parseApiError(errorsQuery.error).message}
            onRetry={() => {
              void errorsQuery.refetch();
            }}
          />
        ) : rowErrors.length === 0 ? (
          <RowErrorsEmptyState status={job.status} />
        ) : (
          <>
            <Table.ScrollContainer minWidth={720}>
              <Table verticalSpacing="sm" highlightOnHover>
                <Table.Thead>
                  <Table.Tr>
                    <Table.Th w={100}>Row #</Table.Th>
                    <Table.Th w={160}>Column</Table.Th>
                    <Table.Th w={220}>Original Value</Table.Th>
                    <Table.Th>Error Message</Table.Th>
                  </Table.Tr>
                </Table.Thead>
                <Table.Tbody>
                  {rowErrors.map((err) => (
                    <Table.Tr key={err.errorId}>
                      <Table.Td>
                        <Text size="sm" fw={600} className="mono-text">
                          {formatNumber(err.recordNumber)}
                        </Text>
                      </Table.Td>
                      <Table.Td>
                        {err.columnName ? (
                          <Code>{err.columnName}</Code>
                        ) : (
                          <Text size="xs" c="dimmed">
                            —
                          </Text>
                        )}
                      </Table.Td>
                      <Table.Td>
                        <Text
                          size="xs"
                          className="mono-text"
                          lineClamp={2}
                          maw={220}
                          c={err.rejectedValue ? 'dark' : 'dimmed'}
                        >
                          {err.rejectedValue || '(empty)'}
                        </Text>
                      </Table.Td>
                      <Table.Td>
                        <Text size="sm" c="red.7">
                          {err.errorMessage}
                        </Text>
                      </Table.Td>
                    </Table.Tr>
                  ))}
                </Table.Tbody>
              </Table>
            </Table.ScrollContainer>

            {totalErrorPages > 1 && (
              <Group justify="flex-end" mt="md">
                <Pagination
                  total={totalErrorPages}
                  value={errorPage}
                  onChange={setErrorPage}
                  size="sm"
                />
              </Group>
            )}
          </>
        )}
      </Card>

      <Modal
        opened={cancelModalOpen}
        onClose={() => {
          if (!cancelMutation.isPending) setCancelModalOpen(false);
        }}
        title="Cancel Import Job"
      >
        <Stack gap="md">
          <Text size="sm">
            Are you sure you want to cancel this import? Records already committed to the database will be retained. Remaining records will not be processed.
          </Text>

          <TextInput
            label="Cancellation Reason (Optional)"
            placeholder="e.g. Incorrect mapping selected"
            value={cancelReason}
            onChange={(e) => setCancelReason(e.currentTarget.value)}
            maxLength={500}
          />

          <Group justify="flex-end">
            <Button
              variant="default"
              disabled={cancelMutation.isPending}
              onClick={() => setCancelModalOpen(false)}
            >
              Keep Running
            </Button>
            <Button
              color="red"
              loading={cancelMutation.isPending}
              onClick={handleConfirmCancel}
            >
              Confirm Cancel
            </Button>
          </Group>
        </Stack>
      </Modal>
    </Stack>
  );
}
