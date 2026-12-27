import {
  Alert,
  Anchor,
  Button,
  Card,
  Center,
  Container,
  Group,
  PasswordInput,
  Stack,
  Text,
  TextInput,
  Title,
} from '@mantine/core';
import { AlertCircle, Database, Lock } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { authApi } from '../api/authApi';
import { useAuthStore } from '../stores/authStore';
import { parseApiError } from '../utils/error';

export function LoginPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();
  const setAuth = useAuthStore((s) => s.setAuth);

  const prefilledTenant = searchParams.get('tenantId') ?? '';
  const sessionExpired = searchParams.get('expired') === '1';

  const [tenantId, setTenantId] = useState(prefilledTenant);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const fromPath =
    (location.state as { from?: { pathname?: string } } | null)?.from?.pathname ??
    '/';

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setErrorMessage(null);
    setFieldErrors({});

    if (!tenantId.trim() || !email.trim() || !password) {
      setErrorMessage('Tenant ID, email, and password are required.');
      return;
    }

    setLoading(true);
    try {
      const response = await authApi.login({
        tenantId: tenantId.trim(),
        email: email.trim(),
        password,
      });
      setAuth(response);
      navigate(fromPath, { replace: true });
    } catch (err) {
      const parsed = parseApiError(err);
      setErrorMessage(parsed.message);
      setFieldErrors(parsed.fieldErrors);
    } finally {
      setLoading(false);
    }
  };

  return (
    <Center mih="100vh" bg="gray.0" p="md">
      <Container size={420} w="100%">
        <Stack gap="lg">
          <Group justify="center" gap="xs">
            <div
              style={{
                width: 36,
                height: 36,
                borderRadius: 8,
                backgroundColor: '#2563eb',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                color: '#ffffff',
              }}
            >
              <Database size={20} />
            </div>
            <Stack gap={0}>
              <Title order={3} fw={700} lh={1.1}>
                ImportFlow
              </Title>
              <Text size="xs" c="dimmed">
                CRM Bulk CSV Import Platform
              </Text>
            </Stack>
          </Group>

          <Card p="xl" shadow="sm">
            <Stack gap="md">
              <div>
                <Title order={4} fw={600}>
                  Sign in to your workspace
                </Title>
                <Text size="sm" c="dimmed">
                  Enter your tenant ID and credentials to continue.
                </Text>
              </div>

              {sessionExpired && (
                <Alert
                  color="amber"
                  variant="light"
                  icon={<AlertCircle size={16} />}
                >
                  Your session has expired. Please sign in again.
                </Alert>
              )}

              {errorMessage && (
                <Alert
                  color="red"
                  variant="light"
                  icon={<AlertCircle size={16} />}
                >
                  {errorMessage}
                </Alert>
              )}

              <form onSubmit={handleSubmit}>
                <Stack gap="sm">
                  <TextInput
                    label="Tenant ID"
                    placeholder="e.g. 1"
                    value={tenantId}
                    onChange={(e) => setTenantId(e.currentTarget.value)}
                    error={fieldErrors.tenantId}
                    required
                    autoComplete="organization"
                  />

                  <TextInput
                    label="Work Email"
                    type="email"
                    placeholder="ops@company.com"
                    value={email}
                    onChange={(e) => setEmail(e.currentTarget.value)}
                    error={fieldErrors.email}
                    required
                    autoComplete="email"
                  />

                  <PasswordInput
                    label="Password"
                    placeholder="Enter your password"
                    value={password}
                    onChange={(e) => setPassword(e.currentTarget.value)}
                    error={fieldErrors.password}
                    required
                    autoComplete="current-password"
                  />

                  <Button
                    type="submit"
                    fullWidth
                    mt="xs"
                    loading={loading}
                    leftSection={<Lock size={15} />}
                  >
                    Sign in
                  </Button>
                </Stack>
              </form>

              <Text size="xs" ta="center" c="dimmed">
                Need a new tenant workspace?{' '}
                <Anchor component={Link} to="/register" fw={500}>
                  Create workspace
                </Anchor>
              </Text>
            </Stack>
          </Card>
        </Stack>
      </Container>
    </Center>
  );
}
