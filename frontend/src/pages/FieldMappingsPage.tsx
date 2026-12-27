import {
  Alert,
  Badge,
  Button,
  Card,
  Code,
  Group,
  Modal,
  Select,
  Stack,
  Table,
  Text,
  TextInput,
  Title,
} from '@mantine/core';
import { Dropzone } from '@mantine/dropzone';
import { notifications } from '@mantine/notifications';
import {
  AlertCircle,
  Columns3,
  Edit3,
  FileSpreadsheet,
  Plus,
  Trash2,
} from 'lucide-react';
import { useState } from 'react';
import {
  EmptyState,
  ErrorState,
  LoadingTableSkeleton,
} from '../components/common/StateViews';
import {
  useCreateMappingMutation,
  useDeleteMappingMutation,
  useMappingsQuery,
  useUpdateMappingMutation,
} from '../hooks/useMappings';
import { CRM_FIELDS, type CrmFieldKey, type MappingResponse } from '../types/api';
import {
  MAX_CSV_FILE_SIZE_BYTES,
  parseCsvPreview,
  validateCsvFile,
} from '../utils/csvPreview';
import { parseApiError } from '../utils/error';
import { formatDateTime, parseMappingRules } from '../utils/format';

type RuleMap = Record<CrmFieldKey, string>;

const EMPTY_RULES: RuleMap = {
  external_ref: '',
  full_name: '',
  email: '',
  phone: '',
  country_code: '',
};

export function FieldMappingsPage() {
  const mappingsQuery = useMappingsQuery();
  const createMutation = useCreateMappingMutation();
  const updateMutation = useUpdateMappingMutation();
  const deleteMutation = useDeleteMappingMutation();

  const [editorOpen, setEditorOpen] = useState(false);
  const [editingMapping, setEditingMapping] = useState<MappingResponse | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<MappingResponse | null>(null);

  const [name, setName] = useState('');
  const [rules, setRules] = useState<RuleMap>(EMPTY_RULES);
  const [csvHeaders, setCsvHeaders] = useState<string[]>([]);
  const [sampleFileName, setSampleFileName] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  const openCreateModal = () => {
    setEditingMapping(null);
    setName('');
    setRules({ ...EMPTY_RULES });
    setCsvHeaders([]);
    setSampleFileName(null);
    setFormError(null);
    setEditorOpen(true);
  };

  const openEditModal = (mapping: MappingResponse) => {
    const parsed = parseMappingRules(mapping.mappingRules);
    const nextRules: RuleMap = {
      external_ref: parsed.external_ref ?? '',
      full_name: parsed.full_name ?? '',
      email: parsed.email ?? '',
      phone: parsed.phone ?? '',
      country_code: parsed.country_code ?? '',
    };
    const existingHeaders = Array.from(
      new Set(Object.values(nextRules).filter((v) => v.trim().length > 0))
    );
    setEditingMapping(mapping);
    setName(mapping.name);
    setRules(nextRules);
    setCsvHeaders(existingHeaders);
    setSampleFileName(null);
    setFormError(null);
    setEditorOpen(true);
  };

  const handleSampleCsv = async (files: File[]) => {
    const file = files[0];
    if (!file) return;
    const err = validateCsvFile(file);
    if (err) {
      setFormError(err);
      return;
    }

    setFormError(null);
    try {
      const preview = await parseCsvPreview(file, 1);
      setCsvHeaders(preview.headers);
      setSampleFileName(file.name);

      // Auto-match obvious header names
      const lowerMap = new Map(preview.headers.map((h) => [h.toLowerCase(), h]));
      setRules((prev) => ({
        external_ref:
          prev.external_ref ||
          lowerMap.get('customer id') ||
          lowerMap.get('external_ref') ||
          '',
        full_name:
          prev.full_name ||
          lowerMap.get('name') ||
          lowerMap.get('full_name') ||
          lowerMap.get('customer name') ||
          '',
        email: prev.email || lowerMap.get('email') || '',
        phone: prev.phone || lowerMap.get('phone') || '',
        country_code:
          prev.country_code ||
          lowerMap.get('country') ||
          lowerMap.get('country_code') ||
          '',
      }));
    } catch (parseErr) {
      setFormError(
        parseErr instanceof Error ? parseErr.message : 'Unable to read CSV headers'
      );
    }
  };

  const validateForm = (): string | null => {
    if (!name.trim()) return 'Mapping name is required.';
    if (name.trim().length > 150) return 'Mapping name cannot exceed 150 characters.';

    const mappedValues: string[] = [];
    for (const field of CRM_FIELDS) {
      const val = rules[field.key].trim();
      if (!val) {
        return `Please map a CSV column for "${field.label}" (${field.key}).`;
      }
      mappedValues.push(val);
    }

    if (new Set(mappedValues).size !== mappedValues.length) {
      return 'Each CSV column can only be mapped to one CRM destination field.';
    }

    return null;
  };

  const handleSave = async () => {
    const validationErr = validateForm();
    if (validationErr) {
      setFormError(validationErr);
      return;
    }

    setFormError(null);
    const trimmedRules: RuleMap = {
      external_ref: rules.external_ref.trim(),
      full_name: rules.full_name.trim(),
      email: rules.email.trim(),
      phone: rules.phone.trim(),
      country_code: rules.country_code.trim(),
    };
    const mappingRulesJson = JSON.stringify(trimmedRules);

    try {
      if (editingMapping) {
        const updated = await updateMutation.mutateAsync({
          id: editingMapping.id,
          payload: { name: name.trim(), mappingRules: mappingRulesJson },
        });
        notifications.show({
          color: 'green',
          title: 'Mapping updated',
          message: `Created "${updated.name}" v${updated.version}.`,
        });
      } else {
        const created = await createMutation.mutateAsync({
          name: name.trim(),
          mappingRules: mappingRulesJson,
        });
        notifications.show({
          color: 'green',
          title: 'Mapping created',
          message: `Saved "${created.name}" (ID #${created.id}).`,
        });
      }
      setEditorOpen(false);
    } catch (err) {
      setFormError(parseApiError(err).message);
    }
  };

  const handleDelete = async () => {
    if (!deleteTarget) return;
    try {
      await deleteMutation.mutateAsync(deleteTarget.id);
      notifications.show({
        color: 'green',
        title: 'Mapping deleted',
        message: `Removed "${deleteTarget.name}" (v${deleteTarget.version}).`,
      });
      setDeleteTarget(null);
    } catch (err) {
      notifications.show({
        color: 'red',
        title: 'Delete failed',
        message: parseApiError(err).message,
      });
    }
  };

  const mappings = mappingsQuery.data ?? [];
  const isSaving = createMutation.isPending || updateMutation.isPending;

  return (
    <Stack gap="lg">
      <Group justify="space-between" align="flex-end" wrap="wrap">
        <div>
          <Title order={2} fw={700}>
            Field Mappings
          </Title>
          <Text size="sm" c="dimmed">
            Configure reusable mappings between CSV header columns and CRM customer fields.
          </Text>
        </div>

        <Button leftSection={<Plus size={15} />} onClick={openCreateModal}>
          Create Mapping
        </Button>
      </Group>

      {mappingsQuery.isLoading ? (
        <LoadingTableSkeleton rows={5} />
      ) : mappingsQuery.isError ? (
        <ErrorState
          message={parseApiError(mappingsQuery.error).message}
          onRetry={() => {
            void mappingsQuery.refetch();
          }}
        />
      ) : mappings.length === 0 ? (
        <EmptyState
          icon={<Columns3 size={24} />}
          title="No field mappings yet"
          description="Upload a sample CSV or define column names to create your first CRM field mapping."
          action={
            <Button leftSection={<Plus size={15} />} onClick={openCreateModal}>
              Create First Mapping
            </Button>
          }
        />
      ) : (
        <Card p="md">
          <Table.ScrollContainer minWidth={780}>
            <Table verticalSpacing="sm" highlightOnHover>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>ID</Table.Th>
                  <Table.Th>Name</Table.Th>
                  <Table.Th>Version</Table.Th>
                  <Table.Th>Column Rules</Table.Th>
                  <Table.Th>Updated At</Table.Th>
                  <Table.Th ta="right">Actions</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {mappings.map((mapping) => {
                  const parsed = parseMappingRules(mapping.mappingRules);
                  return (
                    <Table.Tr key={mapping.id}>
                      <Table.Td>
                        <Text size="sm" fw={600} className="mono-text">
                          #{mapping.id}
                        </Text>
                      </Table.Td>
                      <Table.Td>
                        <Text size="sm" fw={600}>
                          {mapping.name}
                        </Text>
                      </Table.Td>
                      <Table.Td>
                        <Badge variant="light" color="blue" size="sm">
                          v{mapping.version}
                        </Badge>
                      </Table.Td>
                      <Table.Td>
                        <Group gap={6} wrap="wrap">
                          {Object.entries(parsed).map(([field, col]) => (
                            <Badge key={field} variant="outline" color="gray" size="xs">
                              {field} ← {col}
                            </Badge>
                          ))}
                        </Group>
                      </Table.Td>
                      <Table.Td>
                        <Text size="xs" c="dimmed">
                          {formatDateTime(mapping.updatedAt)}
                        </Text>
                      </Table.Td>
                      <Table.Td ta="right">
                        <Group gap={6} justify="flex-end" wrap="nowrap">
                          <Button
                            size="xs"
                            variant="subtle"
                            leftSection={<Edit3 size={13} />}
                            onClick={() => openEditModal(mapping)}
                          >
                            Edit
                          </Button>
                          <Button
                            size="xs"
                            variant="subtle"
                            color="red"
                            leftSection={<Trash2 size={13} />}
                            onClick={() => setDeleteTarget(mapping)}
                          >
                            Delete
                          </Button>
                        </Group>
                      </Table.Td>
                    </Table.Tr>
                  );
                })}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Card>
      )}

      <Modal
        opened={editorOpen}
        onClose={() => setEditorOpen(false)}
        title={
          editingMapping
            ? `Edit Mapping "${editingMapping.name}" (creates new version)`
            : 'Create Field Mapping'
        }
        size="lg"
      >
        <Stack gap="md">
          {formError && (
            <Alert color="red" variant="light" icon={<AlertCircle size={16} />}>
              {formError}
            </Alert>
          )}

          <TextInput
            label="Mapping Name"
            placeholder="e.g. Standard CRM Export"
            value={name}
            onChange={(e) => setName(e.currentTarget.value)}
            required
          />

          <div>
            <Text size="xs" fw={600} mb={6}>
              Sample CSV Header Reader (Optional)
            </Text>
            <Dropzone
              onDrop={handleSampleCsv}
              maxSize={MAX_CSV_FILE_SIZE_BYTES}
              accept={{ 'text/csv': ['.csv'] }}
              multiple={false}
              p="sm"
            >
              <Group justify="center" gap="sm" style={{ pointerEvents: 'none' }}>
                <FileSpreadsheet size={18} color="#2563eb" />
                <Text size="xs" c="dimmed">
                  {sampleFileName
                    ? `Loaded headers from ${sampleFileName} (${csvHeaders.length} columns)`
                    : 'Drop a sample .csv file here to auto-populate column choices'}
                </Text>
              </Group>
            </Dropzone>
          </div>

          <Stack gap="xs">
            <Text size="xs" fw={600}>
              Destination CRM Fields
            </Text>
            {CRM_FIELDS.map((field) => (
              <Card key={field.key} p="sm" bg="gray.0">
                <Group justify="space-between" align="flex-start" wrap="wrap" gap="sm">
                  <div style={{ flex: 1, minWidth: 200 }}>
                    <Group gap={6}>
                      <Text size="sm" fw={600}>
                        {field.label}
                      </Text>
                      <Code>{field.key}</Code>
                      <Badge
                        size="xs"
                        color={field.requiredInRow ? 'red' : 'gray'}
                        variant="light"
                      >
                        {field.requiredInRow ? 'Required Value' : 'Optional Value'}
                      </Badge>
                    </Group>
                    <Text size="xs" c="dimmed" mt={2}>
                      {field.validationHint}
                    </Text>
                  </div>

                  {csvHeaders.length > 0 ? (
                    <Select
                      placeholder="Select CSV column"
                      value={rules[field.key] || null}
                      onChange={(val) =>
                        setRules((prev) => ({
                          ...prev,
                          [field.key]: val ?? '',
                        }))
                      }
                      data={csvHeaders}
                      searchable
                      w={220}
                    />
                  ) : (
                    <TextInput
                      placeholder="CSV column header"
                      value={rules[field.key]}
                      onChange={(e) => {
                        const value = e.currentTarget.value;
                        setRules((prev) => ({
                          ...prev,
                          [field.key]: value,
                        }));
                      }}
                      w={220}
                    />
                  )}
                </Group>
              </Card>
            ))}
          </Stack>

          <Group justify="flex-end" mt="sm">
            <Button variant="default" onClick={() => setEditorOpen(false)}>
              Cancel
            </Button>
            <Button loading={isSaving} onClick={handleSave}>
              {editingMapping ? 'Save New Version' : 'Create Mapping'}
            </Button>
          </Group>
        </Stack>
      </Modal>

      <Modal
        opened={Boolean(deleteTarget)}
        onClose={() => setDeleteTarget(null)}
        title="Delete Field Mapping"
        size="sm"
      >
        <Stack gap="md">
          <Text size="sm">
            Are you sure you want to delete{' '}
            <Text span fw={600}>
              {deleteTarget?.name}
            </Text>{' '}
            (v{deleteTarget?.version})? Existing import jobs retain their own mapping snapshot.
          </Text>
          <Group justify="flex-end">
            <Button variant="default" onClick={() => setDeleteTarget(null)}>
              Cancel
            </Button>
            <Button
              color="red"
              loading={deleteMutation.isPending}
              onClick={handleDelete}
            >
              Delete
            </Button>
          </Group>
        </Stack>
      </Modal>
    </Stack>
  );
}
