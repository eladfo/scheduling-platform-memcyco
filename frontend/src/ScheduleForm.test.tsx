import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, expect, test, vi } from 'vitest';
import { ScheduleForm } from './ScheduleForm';

const tasks = [
  {
    id: 'log',
    displayName: 'Write a log line',
    schema: [
      { name: 'message', type: 'string' as const, required: true, description: 'text' },
    ],
  },
];

beforeEach(() => vi.restoreAllMocks());

test('builds its inputs from the task schema', () => {
  render(<ScheduleForm tasks={tasks} onSaved={() => {}} />);
  expect(screen.getByLabelText('message')).toBeInTheDocument();
});

test('shows a server field error against the field it names', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue({
      ok: false,
      json: async () => ({
        message: 'Invalid parameters',
        fieldErrors: { 'params.message': 'message is required' },
      }),
    }),
  );

  render(<ScheduleForm tasks={tasks} onSaved={() => {}} />);
  await userEvent.click(screen.getByText('Save'));

  await waitFor(() => {
    const error = screen.getByRole('alert');
    expect(error).toHaveTextContent('message is required');
    // The error belongs to the message field, not somewhere generic.
    expect(error.previousElementSibling).toHaveAttribute('id', 'params.message');
  });
});

test('shows the five run preview returned by the backend', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({
        description: 'Cron 0 0 12 * * ? (Europe/Berlin)',
        runs: ['2026-01-01T11:00:00Z', '2026-01-02T11:00:00Z', '2026-01-03T11:00:00Z',
               '2026-01-04T11:00:00Z', '2026-01-05T11:00:00Z'],
      }),
    }),
  );

  render(<ScheduleForm tasks={tasks} onSaved={() => {}} />);
  await userEvent.click(screen.getByText('Preview next 5 runs'));

  await waitFor(() => {
    expect(screen.getByText(/Cron 0 0 12/)).toBeInTheDocument();
    expect(screen.getAllByRole('listitem')).toHaveLength(5);
  });
});

/** Each timing type must send the shape its backend parser expects. */
test.each([
  ['Interval', { every: 15, unit: 'MINUTES' }],
  ['Weekly', { days: ['MONDAY'], at: '09:30' }],
])('%s sends its own timing spec, not a cron expression', async (label, expected) => {
  const fetchMock = vi.fn().mockResolvedValue({
    ok: true,
    json: async () => ({ description: 'x', runs: [] }),
  });
  vi.stubGlobal('fetch', fetchMock);

  render(<ScheduleForm tasks={tasks} onSaved={() => {}} />);
  await userEvent.selectOptions(screen.getByLabelText('timing'), label);
  await userEvent.click(screen.getByText('Preview next 5 runs'));

  await waitFor(() => {
    const body = JSON.parse(fetchMock.mock.calls[0][1].body);
    expect(body.timingSpec).toEqual(expected);
  });
});

test('weekly days are selectable', async () => {
  render(<ScheduleForm tasks={tasks} onSaved={() => {}} />);
  await userEvent.selectOptions(screen.getByLabelText('timing'), 'Weekly');

  const friday = screen.getByLabelText('FRIDAY');
  expect(friday).not.toBeChecked();
  await userEvent.click(friday);
  expect(friday).toBeChecked();
});
