import { MantineProvider } from '@mantine/core';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { StatusBadge } from '../components/common/StatusBadge';
import { appTheme } from '../styles/theme';

function renderWithMantine(ui: React.ReactElement) {
  return render(
    <MantineProvider theme={appTheme}>{ui}</MantineProvider>
  );
}

describe('StatusBadge', () => {
  it('renders each backend ImportStatus label', () => {
    const { rerender } = renderWithMantine(<StatusBadge status="QUEUED" />);
    expect(screen.getByText('Queued')).toBeInTheDocument();

    rerender(
      <MantineProvider theme={appTheme}>
        <StatusBadge status="PROCESSING" />
      </MantineProvider>
    );
    expect(screen.getByText('Processing')).toBeInTheDocument();

    rerender(
      <MantineProvider theme={appTheme}>
        <StatusBadge status="COMPLETED" />
      </MantineProvider>
    );
    expect(screen.getByText('Completed')).toBeInTheDocument();

    rerender(
      <MantineProvider theme={appTheme}>
        <StatusBadge status="FAILED" />
      </MantineProvider>
    );
    expect(screen.getByText('Failed')).toBeInTheDocument();

    rerender(
      <MantineProvider theme={appTheme}>
        <StatusBadge status="CANCELLED" />
      </MantineProvider>
    );
    expect(screen.getByText('Cancelled')).toBeInTheDocument();
  });
});
