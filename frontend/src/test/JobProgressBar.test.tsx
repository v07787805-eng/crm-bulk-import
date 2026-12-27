import { MantineProvider } from '@mantine/core';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { JobProgressBar } from '../components/common/JobProgressBar';
import { appTheme } from '../styles/theme';

function renderWithMantine(ui: React.ReactElement) {
  return render(
    <MantineProvider theme={appTheme} forceColorScheme="light">
      {ui}
    </MantineProvider>
  );
}

describe('JobProgressBar', () => {
  it('renders 0% for QUEUED with 0/0 records', () => {
    renderWithMantine(
      <JobProgressBar processedRecords={0} totalRecords={0} status="QUEUED" />
    );
    expect(screen.getByText('0%')).toBeInTheDocument();
    expect(screen.getByText('0 / 0')).toBeInTheDocument();
  });

  it('renders exact percentage and formatted counts while PROCESSING', () => {
    renderWithMantine(
      <JobProgressBar
        processedRecords={1250}
        totalRecords={5000}
        status="PROCESSING"
      />
    );
    expect(screen.getByText('25%')).toBeInTheDocument();
    expect(screen.getByText('1,250 / 5,000')).toBeInTheDocument();
  });

  it('renders 100% for COMPLETED and handles FAILED and compact mode', () => {
    const { rerender } = renderWithMantine(
      <JobProgressBar
        processedRecords={100}
        totalRecords={100}
        status="COMPLETED"
      />
    );
    expect(screen.getByText('100%')).toBeInTheDocument();

    rerender(
      <MantineProvider theme={appTheme} forceColorScheme="light">
        <JobProgressBar
          processedRecords={40}
          totalRecords={100}
          status="FAILED"
          compact
        />
      </MantineProvider>
    );
    expect(screen.getByText('40%')).toBeInTheDocument();
    expect(screen.queryByText('40 / 100')).not.toBeInTheDocument();
  });
});
