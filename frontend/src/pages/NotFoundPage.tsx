import { Button, Center, Stack, Text, Title } from '@mantine/core';
import { ArrowLeft } from 'lucide-react';
import { useNavigate } from 'react-router-dom';

export function NotFoundPage() {
  const navigate = useNavigate();

  return (
    <Center mih="70vh">
      <Stack align="center" gap="sm" ta="center">
        <Title order={1} fw={800} c="dimmed">
          404
        </Title>
        <Title order={3} fw={600}>
          Page not found
        </Title>
        <Text size="sm" c="dimmed" maw={360}>
          The page you are looking for does not exist or has been moved.
        </Text>
        <Button
          mt="xs"
          leftSection={<ArrowLeft size={15} />}
          onClick={() => navigate('/')}
        >
          Back to Overview
        </Button>
      </Stack>
    </Center>
  );
}
