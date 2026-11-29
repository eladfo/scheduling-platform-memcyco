export type ParamSpec = {
  name: string;
  type: 'string' | 'integer' | 'boolean';
  required: boolean;
  description: string;
};

export type TaskView = { id: string; displayName: string; schema: ParamSpec[] };

export type ScheduleView = {
  id: string;
  name: string;
  taskId: string;
  timingType: string;
  description: string;
  timezone: string;
  nextRunAt: string | null;
  status: string;
  lastRunStatus: string | null;
};

export type RunView = {
  id: string;
  fireTime: string;
  startedAt: string | null;
  endedAt: string | null;
  status: string;
  attempt: number;
  error: string | null;
};

/** Field-keyed errors, so the form can show them against the right input. */
export type ErrorResponse = { message: string; fieldErrors: Record<string, string> };

async function json<T>(res: Response): Promise<T> {
  if (!res.ok) throw await res.json();
  return res.json();
}

export const api = {
  tasks: () => fetch('/api/tasks').then(json<TaskView[]>),
  schedules: () => fetch('/api/schedules').then(json<ScheduleView[]>),
  runs: (id: string) => fetch(`/api/schedules/${id}/runs`).then(json<RunView[]>),
  preview: (body: unknown) =>
    fetch('/api/preview', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(body),
    }).then(json<{ description: string; runs: string[] }>),
  update: (id: string, body: unknown) =>
    fetch(`/api/schedules/${id}`, {
      method: 'PUT',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(body),
    }).then(json<ScheduleView>),
  create: (body: unknown) =>
    fetch('/api/schedules', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(body),
    }).then(json<ScheduleView>),
  planStatus: () =>
    fetch('/api/plan/status').then(json<{ modelConfigured: boolean; message: string }>),
  plan: (text: string) =>
    fetch('/api/plan', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ text }),
    }).then(json<any>),
  pause: (id: string) => fetch(`/api/schedules/${id}/pause`, { method: 'POST' }),
  resume: (id: string) => fetch(`/api/schedules/${id}/resume`, { method: 'POST' }),
  remove: (id: string) => fetch(`/api/schedules/${id}`, { method: 'DELETE' }),
};
