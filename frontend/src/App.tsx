import { useEffect, useState } from 'react';
import { api, RunView, ScheduleView, TaskView } from './api';
import { ScheduleForm } from './ScheduleForm';

export function App() {
  const [tasks, setTasks] = useState<TaskView[]>([]);
  const [schedules, setSchedules] = useState<ScheduleView[]>([]);
  const [runs, setRuns] = useState<Record<string, RunView[]>>({});
  const [text, setText] = useState('');
  const [plan, setPlan] = useState<any>(null);
  const [editing, setEditing] = useState<{ id: string; name: string } | null>(null);
  const [planStatus, setPlanStatus] = useState<{ modelConfigured: boolean; message: string } | null>(null);

  const refresh = () => api.schedules().then(setSchedules);
  useEffect(() => { api.tasks().then(setTasks); api.planStatus().then(setPlanStatus); refresh(); }, []);

  const showRuns = async (id: string) => setRuns({ ...runs, [id]: await api.runs(id) });

  return (
    <main>
      <h1>Scheduler</h1>

      <section>
        <h2>Describe a schedule</h2>
        {planStatus && !planStatus.modelConfigured && (
          <p role="status">{planStatus.message}</p>
        )}
        <input
          aria-label="plain language"
          disabled={planStatus ? !planStatus.modelConfigured : true}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        <button
          disabled={planStatus ? !planStatus.modelConfigured : true}
          onClick={async () => setPlan(await api.plan(text))}
        >
          Propose
        </button>
        {plan && (
          <div>
            {plan.outcome === 'proposed' && (
              <>
                <p>{plan.restatement}</p>
                <ul>{plan.runs.map((r: string) => <li key={r}>{r}</li>)}</ul>
                <button onClick={async () => { await api.create(plan.proposal); setPlan(null); refresh(); }}>
                  Confirm and save
                </button>
              </>
            )}
            {plan.outcome !== 'proposed' && <p role="alert">{plan.message}</p>}
          </div>
        )}
      </section>

      {tasks.length > 0 && (
        <ScheduleForm
          key={editing?.id ?? 'new'}
          tasks={tasks}
          editing={editing}
          onSaved={() => { setEditing(null); refresh(); }}
        />
      )}

      <section>
        <h2>Schedules</h2>
        <table>
          <thead>
            <tr>
              <th>name</th><th>task</th><th>timing</th><th>next run</th>
              <th>last result</th><th>status</th><th></th>
            </tr>
          </thead>
          <tbody>
            {schedules.map((s) => (
              <tr key={s.id}>
                <td>{s.name}</td>
                <td>{s.taskId}</td>
                <td>{s.description}</td>
                <td>{s.nextRunAt ?? '-'}</td>
                <td>{s.lastRunStatus ?? '-'}</td>
                <td>{s.status}</td>
                <td>
                  <button onClick={async () => { await (s.status === 'PAUSED' ? api.resume(s.id) : api.pause(s.id)); refresh(); }}>
                    {s.status === 'PAUSED' ? 'Resume' : 'Pause'}
                  </button>
                  <button onClick={() => setEditing({ id: s.id, name: s.name })}>Edit</button>
                  <button onClick={() => showRuns(s.id)}>History</button>
                  <button onClick={async () => { await api.remove(s.id); refresh(); }}>Delete</button>
                  {runs[s.id] && (
                    <ul>
                      {runs[s.id].map((r) => (
                        <li key={r.id}>{r.fireTime} {r.status} attempt {r.attempt} {r.error ?? ''}</li>
                      ))}
                    </ul>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </main>
  );
}
