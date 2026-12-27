import {
  Alert,
  Badge,
  Button,
  Card,
  Checkbox,
  Code,
  Group,
  Progress,
  Radio,
  Select,
  Stack,
  Stepper,
  Table,
  Text,
  ThemeIcon,
  Title,
} from '@mantine/core';
import { Dropzone } from '@mantine/dropzone';
import { notifications } from '@mantine/notifications';
import {
  AlertCircle,
  ArrowLeft,
  ArrowRight,
  CheckCircle2,
  Columns3,
  FileSpreadsheet,
  FileUp,
  Send,
  Trash2,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ErrorState, LoadingTableSkeleton } from '../components/common/StateViews';
import { useCreateImportMutation } from '../hooks/useImports';
import { useMappingsQuery } from '../hooks/useMappings';
import { CRM_FIELDS } from '../types/api';
import {
  MAX_CSV_FILE_SIZE_BYTES,
  parseCsvPreview,
  validateCsvFile,
  type CsvPreviewResult,
} from '../utils/csvPreview';
import { parseApiError } from '../utils/error';
import { formatBytes, parseMappingRules } from '../utils/format';

export function ImportPage() {
  const navigate = useNavigate();
  const mappingsQuery = useMappingsQuery();
  const createImportMutation = useCreateImportMutation();

  const [activeStep, setActiveStep] = useState(0);
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [preview, setPreview] = useState<CsvPreviewResult | null>(null);
  const [parsingPreview, setParsingPreview] = useState(false);

  const [selectedMappingId, setSelectedMappingId] = useState<string | null>(null);
  const [dryRun, setDryRun] = useState<boolean>(true);
  const [confirmed, setConfirmed] = useState<boolean>(false);
  const [uploadProgress, setUploadProgress] = useState<number>(0);
  const [idempotencyKey, setIdempotencyKey] = useState<string>(() =>
    crypto.randomUUID()
  );

  const mappings = useMemo(() => mappingsQuery.data ?? [], [mappingsQuery.data]);

  const selectedMapping = useMemo(
    () => mappings.find((m) => String(m.id) === selectedMappingId) ?? null,
    [mappings, selectedMappingId]
  );

  const parsedRules = useMemo(
    () => (selectedMapping ? parseMappingRules(selectedMapping.mappingRules) : {}),
    [selectedMapping]
  );

  const mappingCompatibility = useMemo(() => {
    if (!selectedMapping || !preview) {
      return { valid: false, missingHeaders: [] as string[], unmappedFields: [] as string[] };
    }
    const headerSet = new Set(preview.headers);
    const missingHeaders: string[] = [];
    const unmappedFields: string[] = [];

    for (const field of CRM_FIELDS) {
      const csvCol = parsedRules[field.key];
      if (!csvCol || !csvCol.trim()) {
        unmappedFields.push(field.key);
      } else if (!headerSet.has(csvCol)) {
        missingHeaders.push(`${field.key} → "${csvCol}"`);
      }
    }

    return {
      valid: missingHeaders.length === 0 && unmappedFields.length === 0,
      missingHeaders,
      unmappedFields,
    };
  }, [selectedMapping, parsedRules, preview]);

  const handleFileSelected = async (files: File[]) => {
    const file = files[0];
    if (!file) return;

    const validationErr = validateCsvFile(file);
    if (validationErr) {
      setFileError(validationErr);
      setSelectedFile(null);
      setPreview(null);
      return;
    }

    setFileError(null);
    setSelectedFile(file);
    setParsingPreview(true);
    setConfirmed(false);
    setIdempotencyKey(crypto.randomUUID());

    try {
      const result = await parseCsvPreview(file, 15);
      setPreview(result);
    } catch (err) {
      setFileError(err instanceof Error ? err.message : 'Unable to parse CSV');
      setSelectedFile(null);
      setPreview(null);
    } finally {
      setParsingPreview(false);
    }
  };

  const handleRemoveFile = () => {
    setSelectedFile(null);
    setPreview(null);
    setFileError(null);
    setConfirmed(false);
    setActiveStep(0);
  };

  const handleSubmit = async () => {
    if (!selectedFile || !selectedMapping) return;
    setUploadProgress(0);

    try {
      const response = await createImportMutation.mutateAsync({
        file: selectedFile,
        request: {
          mappingId: selectedMapping.id,
          dryRun,
        },
        idempotencyKey,
        onUploadProgress: setUploadProgress,
      });

      notifications.show({
        color: 'green',
        title: 'Import queued',
        message: `Job #${response.jobId} accepted (${response.status}).`,
      });

      navigate(`/imports/${response.jobId}`);
    } catch (err) {
      const parsed = parseApiError(err);
      notifications.show({
        color: 'red',
        title: 'Import submission failed',
        message: parsed.message,
      });
    }
  };

  const canGoNext = (): boolean => {
    if (activeStep === 0) return Boolean(selectedFile && preview && !parsingPreview);
    if (activeStep === 1) return Boolean(preview);
    if (activeStep === 2) return Boolean(selectedMapping && mappingCompatibility.valid);
    if (activeStep === 3) return true;
    if (activeStep === 4) return confirmed;
    return false;
  };

  return (
    <Stack gap="lg">
      <Group justify="space-between" align="flex-end" wrap="wrap">
        <div>
          <Title order={2} fw={700}>
            Import Customers from CSV
          </Title>
          <Text size="sm" c="dimmed">
            Upload a UTF-8 CSV file (up to 50 MB), verify column mapping, and queue an asynchronous import job.
          </Text>
        </div>
      </Group>

      <Card p="lg">
        <Stepper
          active={activeStep}
          onStepClick={(step) => {
            if (step < activeStep) setActiveStep(step);
          }}
          size="sm"
          allowNextStepsSelect={false}
        >
          <Stepper.Step label="Upload CSV" description="Select file" />
          <Stepper.Step label="Preview" description="Inspect rows" />
          <Stepper.Step label="Mapping" description="Match columns" />
          <Stepper.Step label="Options" description="Dry run / Live" />
          <Stepper.Step label="Review" description="Confirm & submit" />
        </Stepper>

        <Stack mt="xl" gap="md">
          {activeStep === 0 && (
            <Stack gap="md">
              {fileError && (
                <Alert
                  color="red"
                  variant="light"
                  icon={<AlertCircle size={16} />}
                >
                  {fileError}
                </Alert>
              )}

              {!selectedFile ? (
                <Dropzone
                  onDrop={handleFileSelected}
                  onReject={(rejections) => {
                    const reason =
                      rejections[0]?.errors[0]?.message ??
                      'Invalid file. Must be a .csv file under 50 MB.';
                    setFileError(reason);
                  }}
                  maxSize={MAX_CSV_FILE_SIZE_BYTES}
                  accept={{ 'text/csv': ['.csv'] }}
                  multiple={false}
                  loading={parsingPreview}
                >
                  <Group
                    justify="center"
                    gap="xl"
                    mih={180}
                    style={{ pointerEvents: 'none' }}
                  >
                    <ThemeIcon size={54} radius="xl" variant="light" color="blue">
                      <FileUp size={26} />
                    </ThemeIcon>
                    <div>
                      <Text size="lg" fw={600}>
                        Drag and drop your CSV file here
                      </Text>
                      <Text size="sm" c="dimmed" mt={4}>
                        Or click to browse. UTF-8 .csv files only, maximum 50 MB.
                      </Text>
                    </div>
                  </Group>
                </Dropzone>
              ) : (
                <Card p="md" bg="gray.0">
                  <Group justify="space-between" wrap="wrap">
                    <Group gap="sm">
                      <ThemeIcon size={40} variant="light" color="green">
                        <FileSpreadsheet size={20} />
                      </ThemeIcon>
                      <div>
                        <Text size="sm" fw={600}>
                          {selectedFile.name}
                        </Text>
                        <Text size="xs" c="dimmed">
                          {formatBytes(selectedFile.size)} ·{' '}
                          {preview ? `${preview.headers.length} columns detected` : 'Parsing headers...'}
                        </Text>
                      </div>
                    </Group>

                    <Button
                      variant="light"
                      color="red"
                      size="xs"
                      leftSection={<Trash2 size={14} />}
                      onClick={handleRemoveFile}
                    >
                      Remove &amp; replace
                    </Button>
                  </Group>
                </Card>
              )}
            </Stack>
          )}

          {activeStep === 1 && preview && (
            <Stack gap="md">
              <Group justify="space-between" wrap="wrap">
                <div>
                  <Text size="sm" fw={600}>
                    CSV Data Preview
                  </Text>
                  <Text size="xs" c="dimmed">
                    Showing {preview.rows.length} sample row(s) across{' '}
                    {preview.headers.length} column(s)
                    {preview.hasMoreRows ? ' (streamed preview — full file is processed on server)' : ''}.
                  </Text>
                </div>
                <Group gap={6} wrap="wrap">
                  {preview.headers.map((h) => (
                    <Badge key={h} variant="light" color="gray" size="sm">
                      {h}
                    </Badge>
                  ))}
                </Group>
              </Group>

              <Table.ScrollContainer minWidth={640}>
                <Table striped withTableBorder withColumnBorders verticalSpacing="xs">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th w={60}>#</Table.Th>
                      {preview.headers.map((header) => (
                        <Table.Th key={header}>{header}</Table.Th>
                      ))}
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {preview.rows.map((row, idx) => (
                      <Table.Tr key={idx}>
                        <Table.Td>
                          <Text size="xs" c="dimmed" className="mono-text">
                            {idx + 1}
                          </Text>
                        </Table.Td>
                        {preview.headers.map((header) => (
                          <Table.Td key={header}>
                            <Text size="xs" lineClamp={1} maw={200}>
                              {row[header] ?? ''}
                            </Text>
                          </Table.Td>
                        ))}
                      </Table.Tr>
                    ))}
                  </Table.Tbody>
                </Table>
              </Table.ScrollContainer>
            </Stack>
          )}

          {activeStep === 2 && (
            <Stack gap="md">
              <Group justify="space-between" align="flex-end" wrap="wrap">
                <div>
                  <Text size="sm" fw={600}>
                    Select Saved Field Mapping
                  </Text>
                  <Text size="xs" c="dimmed">
                    Choose a mapping that matches the columns in your CSV file.
                  </Text>
                </div>
                <Button
                  variant="light"
                  size="xs"
                  leftSection={<Columns3 size={14} />}
                  onClick={() => navigate('/mappings')}
                >
                  Manage Mappings
                </Button>
              </Group>

              {mappingsQuery.isLoading ? (
                <LoadingTableSkeleton rows={3} />
              ) : mappingsQuery.isError ? (
                <ErrorState
                  message={parseApiError(mappingsQuery.error).message}
                  onRetry={() => {
                    void mappingsQuery.refetch();
                  }}
                />
              ) : mappings.length === 0 ? (
                <Alert
                  color="amber"
                  variant="light"
                  icon={<AlertCircle size={16} />}
                  title="No saved mappings found"
                >
                  <Stack gap="xs">
                    <Text size="sm">
                      Create a column mapping first so the backend knows how to map your CSV headers to CRM customer fields.
                    </Text>
                    <Group>
                      <Button size="xs" onClick={() => navigate('/mappings')}>
                        Go to Mapping Editor
                      </Button>
                    </Group>
                  </Stack>
                </Alert>
              ) : (
                <>
                  <Select
                    label="Column Mapping"
                    placeholder="Choose a saved mapping"
                    value={selectedMappingId}
                    onChange={setSelectedMappingId}
                    data={mappings.map((m) => ({
                      value: String(m.id),
                      label: `${m.name} (v${m.version} · ID #${m.id})`,
                    }))}
                    searchable
                  />

                  {selectedMapping && (
                    <Stack gap="sm">
                      {!mappingCompatibility.valid && (
                        <Alert
                          color="red"
                          variant="light"
                          icon={<AlertCircle size={16} />}
                          title="Mapping incompatible with uploaded CSV"
                        >
                          {mappingCompatibility.unmappedFields.length > 0 && (
                            <Text size="xs">
                              Missing CRM field rules:{' '}
                              {mappingCompatibility.unmappedFields.join(', ')}
                            </Text>
                          )}
                          {mappingCompatibility.missingHeaders.length > 0 && (
                            <Text size="xs">
                              CSV columns not found in file:{' '}
                              {mappingCompatibility.missingHeaders.join(', ')}
                            </Text>
                          )}
                        </Alert>
                      )}

                      {mappingCompatibility.valid && (
                        <Alert
                          color="green"
                          variant="light"
                          icon={<CheckCircle2 size={16} />}
                        >
                          All 5 CRM fields match headers in {selectedFile?.name}.
                        </Alert>
                      )}

                      <Table withTableBorder verticalSpacing="xs">
                        <Table.Thead>
                          <Table.Tr>
                            <Table.Th>CRM Destination Field</Table.Th>
                            <Table.Th>Required in Row</Table.Th>
                            <Table.Th>Mapped CSV Column</Table.Th>
                            <Table.Th>Status</Table.Th>
                          </Table.Tr>
                        </Table.Thead>
                        <Table.Tbody>
                          {CRM_FIELDS.map((field) => {
                            const csvCol = parsedRules[field.key];
                            const existsInCsv =
                              Boolean(csvCol) &&
                              Boolean(preview?.headers.includes(csvCol));
                            return (
                              <Table.Tr key={field.key}>
                                <Table.Td>
                                  <Text size="sm" fw={500}>
                                    {field.label}{' '}
                                    <Code>{field.key}</Code>
                                  </Text>
                                </Table.Td>
                                <Table.Td>
                                  <Badge
                                    size="xs"
                                    color={field.requiredInRow ? 'red' : 'gray'}
                                    variant="light"
                                  >
                                    {field.requiredInRow ? 'Required' : 'Optional'}
                                  </Badge>
                                </Table.Td>
                                <Table.Td>
                                  <Text size="sm" className="mono-text">
                                    {csvCol || '—'}
                                  </Text>
                                </Table.Td>
                                <Table.Td>
                                  <Badge
                                    size="xs"
                                    color={existsInCsv ? 'green' : 'red'}
                                    variant="light"
                                  >
                                    {existsInCsv ? 'Matched' : 'Missing'}
                                  </Badge>
                                </Table.Td>
                              </Table.Tr>
                            );
                          })}
                        </Table.Tbody>
                      </Table>
                    </Stack>
                  )}
                </>
              )}
            </Stack>
          )}

          {activeStep === 3 && (
            <Stack gap="md">
              <div>
                <Text size="sm" fw={600}>
                  Execution Mode
                </Text>
                <Text size="xs" c="dimmed">
                  Choose whether to validate rows without persisting customers (Dry Run) or execute a live CRM import.
                </Text>
              </div>

              <Radio.Group
                value={dryRun ? 'dry' : 'live'}
                onChange={(val) => setDryRun(val === 'dry')}
              >
                <Stack gap="sm">
                  <Card
                    p="md"
                    style={{
                      borderColor: dryRun ? '#2563eb' : undefined,
                      cursor: 'pointer',
                    }}
                    onClick={() => setDryRun(true)}
                  >
                    <Radio
                      value="dry"
                      label="Dry Run (Validate Only)"
                      description="Parses and validates every row and records row-level errors, without creating customer records in the database."
                    />
                  </Card>

                  <Card
                    p="md"
                    style={{
                      borderColor: !dryRun ? '#2563eb' : undefined,
                      cursor: 'pointer',
                    }}
                    onClick={() => setDryRun(false)}
                  >
                    <Radio
                      value="live"
                      label="Live Import (Create Customers)"
                      description="Validates every row, inserts valid customers into the CRM database, and logs invalid rows to the error report."
                    />
                  </Card>
                </Stack>
              </Radio.Group>
            </Stack>
          )}

          {activeStep === 4 && selectedFile && selectedMapping && (
            <Stack gap="md">
              <div>
                <Text size="sm" fw={600}>
                  Review &amp; Confirm Import
                </Text>
                <Text size="xs" c="dimmed">
                  Verify all settings before queuing the asynchronous import job.
                </Text>
              </div>

              <Card p="md" bg="gray.0">
                <Stack gap="xs">
                  <Group justify="space-between">
                    <Text size="xs" c="dimmed">
                      CSV File
                    </Text>
                    <Text size="sm" fw={600}>
                      {selectedFile.name} ({formatBytes(selectedFile.size)})
                    </Text>
                  </Group>
                  <Group justify="space-between">
                    <Text size="xs" c="dimmed">
                      Field Mapping
                    </Text>
                    <Text size="sm" fw={600}>
                      {selectedMapping.name} (v{selectedMapping.version} · ID #{selectedMapping.id})
                    </Text>
                  </Group>
                  <Group justify="space-between">
                    <Text size="xs" c="dimmed">
                      Execution Mode
                    </Text>
                    <Badge color={dryRun ? 'amber' : 'blue'} variant="light">
                      {dryRun ? 'Dry Run (No DB Writes)' : 'Live Import'}
                    </Badge>
                  </Group>
                  <Group justify="space-between">
                    <Text size="xs" c="dimmed">
                      Idempotency-Key
                    </Text>
                    <Code>{idempotencyKey}</Code>
                  </Group>
                </Stack>
              </Card>

              <Checkbox
                checked={confirmed}
                onChange={(e) => setConfirmed(e.currentTarget.checked)}
                label={
                  dryRun
                    ? 'I confirm I want to run a dry-run validation job on this CSV.'
                    : 'I confirm I want to import valid customer records from this CSV into the CRM database.'
                }
              />

              {createImportMutation.isPending && (
                <Stack gap={4}>
                  <Group justify="space-between">
                    <Text size="xs" fw={500}>
                      Uploading CSV to backend...
                    </Text>
                    <Text size="xs" className="mono-text">
                      {uploadProgress}%
                    </Text>
                  </Group>
                  <Progress value={uploadProgress} animated />
                </Stack>
              )}

              {createImportMutation.isError && (
                <Alert
                  color="red"
                  variant="light"
                  icon={<AlertCircle size={16} />}
                >
                  {parseApiError(createImportMutation.error).message}
                </Alert>
              )}
            </Stack>
          )}

          <Group justify="space-between" mt="md">
            <Button
              variant="default"
              leftSection={<ArrowLeft size={15} />}
              disabled={activeStep === 0 || createImportMutation.isPending}
              onClick={() => setActiveStep((s) => Math.max(0, s - 1))}
            >
              Back
            </Button>

            {activeStep < 4 ? (
              <Button
                rightSection={<ArrowRight size={15} />}
                disabled={!canGoNext()}
                onClick={() => setActiveStep((s) => Math.min(4, s + 1))}
              >
                Continue
              </Button>
            ) : (
              <Button
                color="blue"
                leftSection={<Send size={15} />}
                disabled={!confirmed || createImportMutation.isPending}
                loading={createImportMutation.isPending}
                onClick={handleSubmit}
              >
                Submit Import Job
              </Button>
            )}
          </Group>
        </Stack>
      </Card>
    </Stack>
  );
}
