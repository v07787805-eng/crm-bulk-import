import {
  AppShell,
  Avatar,
  Badge,
  Breadcrumbs,
  Burger,
  Button,
  Divider,
  Group,
  Menu,
  NavLink,
  ScrollArea,
  Stack,
  Text,
  UnstyledButton,
} from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import {
  AlertTriangle,
  ChevronDown,
  Columns3,
  Database,
  FileUp,
  History,
  LayoutDashboard,
  LogOut,
  Plus,
  Settings,
} from 'lucide-react';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuthStore } from '../../stores/authStore';

interface NavItem {
  label: string;
  path: string;
  icon: React.ReactNode;
  matchExact?: boolean;
}

const NAV_ITEMS: NavItem[] = [
  {
    label: 'Overview',
    path: '/',
    icon: <LayoutDashboard size={17} />,
    matchExact: true,
  },
  {
    label: 'Import Data',
    path: '/imports/new',
    icon: <FileUp size={17} />,
    matchExact: true,
  },
  {
    label: 'Import Jobs',
    path: '/imports',
    icon: <History size={17} />,
    matchExact: true,
  },
  {
    label: 'Field Mappings',
    path: '/mappings',
    icon: <Columns3 size={17} />,
    matchExact: true,
  },
  {
    label: 'Failed Imports',
    path: '/imports/failed',
    icon: <AlertTriangle size={17} />,
    matchExact: true,
  },
  {
    label: 'Settings',
    path: '/settings',
    icon: <Settings size={17} />,
    matchExact: true,
  },
];

function getBreadcrumbItems(pathname: string): { label: string; path: string }[] {
  if (pathname === '/') return [{ label: 'Overview', path: '/' }];
  if (pathname === '/imports/new') {
    return [
      { label: 'Overview', path: '/' },
      { label: 'Import Data', path: '/imports/new' },
    ];
  }
  if (pathname === '/imports/failed') {
    return [
      { label: 'Overview', path: '/' },
      { label: 'Failed Imports', path: '/imports/failed' },
    ];
  }
  if (pathname === '/imports') {
    return [
      { label: 'Overview', path: '/' },
      { label: 'Import Jobs', path: '/imports' },
    ];
  }
  if (pathname.startsWith('/imports/')) {
    const id = pathname.split('/')[2];
    return [
      { label: 'Overview', path: '/' },
      { label: 'Import Jobs', path: '/imports' },
      { label: `Job #${id}`, path: pathname },
    ];
  }
  if (pathname === '/mappings') {
    return [
      { label: 'Overview', path: '/' },
      { label: 'Field Mappings', path: '/mappings' },
    ];
  }
  if (pathname === '/settings') {
    return [
      { label: 'Overview', path: '/' },
      { label: 'Settings', path: '/settings' },
    ];
  }
  return [{ label: 'Overview', path: '/' }];
}

export function AppShellLayout() {
  const [opened, { toggle, close }] = useDisclosure(false);
  const location = useLocation();
  const navigate = useNavigate();
  const user = useAuthStore((s) => s.user);
  const clearAuth = useAuthStore((s) => s.clearAuth);

  const breadcrumbs = getBreadcrumbItems(location.pathname);

  const handleLogout = () => {
    clearAuth();
    navigate('/login', { replace: true });
  };

  const initials = (user?.name ?? 'U')
    .split(' ')
    .map((p) => p[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();

  return (
    <AppShell
      header={{ height: 60 }}
      navbar={{
        width: 248,
        breakpoint: 'sm',
        collapsed: { mobile: !opened },
      }}
      padding="lg"
    >
      <AppShell.Header
        style={{
          borderBottom: '1px solid var(--surface-border)',
          backgroundColor: '#ffffff',
        }}
      >
        <Group h="100%" px="md" justify="space-between" wrap="nowrap">
          <Group gap="sm" wrap="nowrap">
            <Burger
              opened={opened}
              onClick={toggle}
              hiddenFrom="sm"
              size="sm"
              aria-label="Toggle navigation"
            />
            <Breadcrumbs separator="/" fz="sm" visibleFrom="xs">
              {breadcrumbs.map((crumb, idx) => {
                const isLast = idx === breadcrumbs.length - 1;
                return isLast ? (
                  <Text key={crumb.path} size="sm" fw={600} c="dark.8">
                    {crumb.label}
                  </Text>
                ) : (
                  <UnstyledButton
                    key={crumb.path}
                    onClick={() => navigate(crumb.path)}
                    style={{ color: '#64748b', fontSize: 14 }}
                  >
                    {crumb.label}
                  </UnstyledButton>
                );
              })}
            </Breadcrumbs>
          </Group>

          <Group gap="sm" wrap="nowrap">
            <Button
              size="xs"
              leftSection={<Plus size={14} />}
              onClick={() => navigate('/imports/new')}
            >
              New Import
            </Button>

            <Menu shadow="md" width={230} position="bottom-end">
              <Menu.Target>
                <UnstyledButton
                  aria-label="User menu"
                  style={{
                    padding: '4px 8px',
                    borderRadius: 8,
                    border: '1px solid #e2e8f0',
                  }}
                >
                  <Group gap={8} wrap="nowrap">
                    <Avatar size={26} radius="xl" color="blue">
                      {initials}
                    </Avatar>
                    <Stack gap={0} visibleFrom="sm">
                      <Text size="xs" fw={600} lh={1.2}>
                        {user?.name ?? 'User'}
                      </Text>
                      <Text size="10px" c="dimmed" lh={1.2}>
                        Tenant #{user?.tenantId ?? '—'}
                      </Text>
                    </Stack>
                    <ChevronDown size={14} color="#64748b" />
                  </Group>
                </UnstyledButton>
              </Menu.Target>

              <Menu.Dropdown>
                <Menu.Label>
                  <Text size="xs" fw={600} c="dark">
                    {user?.email}
                  </Text>
                  <Text size="11px" c="dimmed">
                    Tenant #{user?.tenantId} · {user?.role}
                  </Text>
                </Menu.Label>
                <Menu.Divider />
                <Menu.Item
                  leftSection={<Settings size={14} />}
                  onClick={() => navigate('/settings')}
                >
                  Workspace Settings
                </Menu.Item>
                <Menu.Item
                  color="red"
                  leftSection={<LogOut size={14} />}
                  onClick={handleLogout}
                >
                  Sign out
                </Menu.Item>
              </Menu.Dropdown>
            </Menu>
          </Group>
        </Group>
      </AppShell.Header>

      <AppShell.Navbar
        p="md"
        style={{
          backgroundColor: 'var(--sidebar-bg)',
          borderRight: '1px solid var(--sidebar-border)',
        }}
      >
        <AppShell.Section>
          <UnstyledButton
            onClick={() => {
              navigate('/');
              close();
            }}
            aria-label="Go to Overview"
            style={{
              width: '100%',
              padding: '6px 8px',
              marginBottom: 16,
              borderRadius: 8,
              cursor: 'pointer',
            }}
          >
            <Group gap="xs">
              <div
                style={{
                  width: 32,
                  height: 32,
                  borderRadius: 8,
                  backgroundColor: '#2563eb',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  color: '#ffffff',
                }}
              >
                <Database size={18} />
              </div>
              <Stack gap={0}>
                <Text size="sm" fw={700} c="white" lh={1.2}>
                  ImportFlow
                </Text>
                <Text size="11px" c="gray.5" lh={1.2}>
                  CRM Bulk CSV Engine
                </Text>
              </Stack>
            </Group>
          </UnstyledButton>
        </AppShell.Section>

        <AppShell.Section grow component={ScrollArea}>
          <Stack gap={4}>
            {NAV_ITEMS.map((item) => {
              const isActive = item.matchExact
                ? location.pathname === item.path
                : location.pathname.startsWith(item.path);

              return (
                <NavLink
                  key={item.path}
                  label={item.label}
                  leftSection={item.icon}
                  active={isActive}
                  onClick={() => {
                    navigate(item.path);
                    close();
                  }}
                  styles={{
                    root: {
                      borderRadius: 8,
                      color: isActive ? '#ffffff' : '#cbd5e1',
                      backgroundColor: isActive
                        ? 'rgba(37, 99, 235, 0.24)'
                        : 'transparent',
                      fontWeight: isActive ? 600 : 500,
                    },
                    label: {
                      fontSize: 13.5,
                    },
                  }}
                />
              );
            })}
          </Stack>
        </AppShell.Section>

        <AppShell.Section>
          <Divider color="dark.5" mb="sm" />
          <Group justify="space-between" px="xs">
            <Text size="xs" c="gray.5">
              Tenant ID
            </Text>
            <Badge size="xs" variant="light" color="blue" className="mono-text">
              #{user?.tenantId ?? '—'}
            </Badge>
          </Group>
        </AppShell.Section>
      </AppShell.Navbar>

      <AppShell.Main>
        <div style={{ maxWidth: 1320, margin: '0 auto' }}>
          <Outlet />
        </div>
      </AppShell.Main>
    </AppShell>
  );
}
