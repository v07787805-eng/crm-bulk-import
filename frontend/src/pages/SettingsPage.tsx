import { Badge, Card, Code, Group, SimpleGrid, Stack, Text, Title } from '@mantine/core';
import { useAuthStore } from '../stores/authStore';

export function SettingsPage() {
  const user = useAuthStore((s) => s.user);
  const apiBaseUrl =
    import.meta.env.VITE_API_BASE_URL || '(Vite dev proxy → http://localhost:8081)';
  const appEnv = import.meta.env.VITE_APP_ENV || 'development';

  return (
    <Stack gap="lg">
      <div>
        <Title order={2} fw={700}>
          Workspace Settings
        </Title>
        <Text size="sm" c="dimmed">
          Authenticated session details and backend platform configuration.
        </Text>
      </div>

      <SimpleGrid cols={{ base: 1, md: 2 }} spacing="md">
        <Card p="lg">
          <Title order={4} fw={600} mb="md">
            Authenticated Session
          </Title>
          <Stack gap="sm">
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Name
              </Text>
              <Text size="sm" fw={600}>
                {user?.name ?? '—'}
              </Text>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Email
              </Text>
              <Text size="sm" fw={500}>
                {user?.email ?? '—'}
              </Text>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Tenant ID
              </Text>
              <Badge variant="light" color="blue" className="mono-text">
                #{user?.tenantId ?? '—'}
              </Badge>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                User ID
              </Text>
              <Code>{user?.userId ?? '—'}</Code>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Role
              </Text>
              <Badge variant="outline" color="gray">
                {user?.role ?? 'USER'}
              </Badge>
            </Group>
          </Stack>
        </Card>

        <Card p="lg">
          <Title order={4} fw={600} mb="md">
            Platform Limits &amp; Environment
          </Title>
          <Stack gap="sm">
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Environment
              </Text>
              <Badge variant="light" color="green">
                {appEnv}
              </Badge>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                API Endpoint
              </Text>
              <Code>{apiBaseUrl}</Code>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Max CSV File Size
              </Text>
              <Text size="sm" fw={500}>
                50 MB (UTF-8 .csv)
              </Text>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Retry Policy
              </Text>
              <Text size="sm" fw={500}>
                Up to 5 attempts (30s–900s backoff)
              </Text>
            </Group>
            <Group justify="space-between">
              <Text size="sm" c="dimmed">
                Batch Size
              </Text>
              <Text size="sm" fw={500}>
                500 rows per checkpoint
              </Text>
            </Group>
          </Stack>
        </Card>
      </SimpleGrid>
    </Stack>
  );
}
