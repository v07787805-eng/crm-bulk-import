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
import { AlertCircle, CheckCircle2, Database, UserPlus } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { authApi } from '../api/authApi';
import type { RegisterResponse } from '../types/api';
import { parseApiError } from '../utils/error';

export function RegisterPage() {
  const navigate = useNavigate();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [tenantName, setTenantName] = useState('');
  const [loading, setLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [created, setCreated] = useState<RegisterResponse | null>(null);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setErrorMessage(null);
    setFieldErrors({});

    if (password.length < 8 || password.length > 72) {
      setFieldErrors({ password: 'Password must contain 8 to 72 characters' });
      return;
    }

    setLoading(true);
    try {
      const response = await authApi.register({
        name: name.trim(),
        email: email.trim(),
        password,
        tenantName: tenantName.trim(),
      });
      setCreated(response);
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
      <Container size={440} w="100%">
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
            {created ? (
              <Stack gap="md">
                <Alert
                  color="green"
                  variant="light"
                  icon={<CheckCircle2 size={18} />}
                  title="Workspace created"
                >
                  <Stack gap={4}>
                    <Text size="sm">{created.message}</Text>
                    <Text size="sm" fw={600}>
                      Your Tenant ID is:{' '}
                      <span className="mono-text">{created.tenantId}</span>
                    </Text>
                    <Text size="xs" c="dimmed">
                      Save this Tenant ID — it is required when signing in.
                    </Text>
                  </Stack>
                </Alert>
                <Button
                  fullWidth
                  onClick={() => navigate(`/login?tenantId=${created.tenantId}`)}
                >
                  Continue to Sign in
                </Button>
              </Stack>
            ) : (
              <Stack gap="md">
                <div>
                  <Title order={4} fw={600}>
                    Create workspace
                  </Title>
                  <Text size="sm" c="dimmed">
                    Provision a new tenant organization and admin account.
                  </Text>
                </div>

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
                      label="Organization / Tenant Name"
                      placeholder="Acme Corp"
                      value={tenantName}
                      onChange={(e) => setTenantName(e.currentTarget.value)}
                      error={fieldErrors.tenantName}
                      required
                    />

                    <TextInput
                      label="Full Name"
                      placeholder="Jane Doe"
                      value={name}
                      onChange={(e) => setName(e.currentTarget.value)}
                      error={fieldErrors.name}
                      required
                    />

                    <TextInput
                      label="Work Email"
                      type="email"
                      placeholder="jane@acme.com"
                      value={email}
                      onChange={(e) => setEmail(e.currentTarget.value)}
                      error={fieldErrors.email}
                      required
                    />

                    <PasswordInput
                      label="Password"
                      placeholder="8 to 72 characters"
                      value={password}
                      onChange={(e) => setPassword(e.currentTarget.value)}
                      error={fieldErrors.password}
                      required
                    />

                    <Button
                      type="submit"
                      fullWidth
                      mt="xs"
                      loading={loading}
                      leftSection={<UserPlus size={15} />}
                    >
                      Create workspace
                    </Button>
                  </Stack>
                </form>

                <Text size="xs" ta="center" c="dimmed">
                  Already have a workspace?{' '}
                  <Anchor component={Link} to="/login" fw={500}>
                    Sign in
                  </Anchor>
                </Text>
              </Stack>
            )}
          </Card>
        </Stack>
      </Container>
    </Center>
  );
}
