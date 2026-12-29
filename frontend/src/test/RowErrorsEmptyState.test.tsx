import { MantineProvider } from '@mantine/core';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { RowErrorsEmptyState } from '../components/jobs/RowErrorsEmptyState';
import { appTheme } from '../styles/theme';

function renderWithMantine(ui: React.ReactElement) {
  return render(
    <MantineProvider theme={appTheme} forceColorScheme="light">
      {ui}
    </MantineProvider>
  );
}

describe('RowErrorsEmptyState', () => {
  it('shows operational failure message when a FAILED job has zero row-level errors', () => {
    renderWithMantine(<RowErrorsEmptyState status="FAILED" />);
    expect(
      screen.getByText(
        'This job failed during processing. No row-level validation errors were recorded.'
      )
    ).toBeInTheDocument();
  });

  it('shows processing message while job is still running', () => {
    renderWithMantine(<RowErrorsEmptyState status="PROCESSING" />);
    expect(
      screen.getByText('No validation errors recorded so far while processing.')
    ).toBeInTheDocument();
  });

  it('shows success validation message when a COMPLETED job has zero row-level errors', () => {
    renderWithMantine(<RowErrorsEmptyState status="COMPLETED" />);
    expect(
      screen.getByText(
        'Every row in this import passed validation without errors.'
      )
    ).toBeInTheDocument();
  });

  it('shows cancellation message when a CANCELLED job has zero row-level errors', () => {
    renderWithMantine(<RowErrorsEmptyState status="CANCELLED" />);
    expect(
      screen.getByText(
        'This import was cancelled. No row-level validation errors were recorded for the processed records.'
      )
    ).toBeInTheDocument();
  });
});
