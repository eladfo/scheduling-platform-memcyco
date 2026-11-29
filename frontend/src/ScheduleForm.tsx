import { useState } from 'react';
import { api, ErrorResponse, ParamSpec, TaskView } from './api';

/** Builds its parameter inputs from the task's schema, never from a hardcoded list. */
export function ScheduleForm({
  tasks,
  onSaved,
  editing,
}: {
  tasks: TaskView[];
  onSaved: () => void;
  editing?: { id: string; name: string } | null;
}) {
  const [name, setName] = useState('');
  const [taskId, setTaskId] = useState(tasks[0]?.id ?? '');
  const [params, setParams] = useState<Record<string, unknown>>({});
  const [timingType, setTimingType] = useState('CRON');
  const [expression, setExpression] = useState('0 0 12 * * ?');
  const [timezone, setTimezone] = useState('Europe/Berlin');
  const [preview, setPreview] = useState<{ description: string; runs: string[] } | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});

  const task = tasks.find((t) => t.id === taskId);
  const timingSpec = { expression };

  const showPreview = async () => {
    setErrors({});
    try {
      setPreview(await api.preview({ timingType, timingSpec, timezone }));
    } catch (e) {
      setErrors((e as ErrorResponse).fieldErrors ?? {});
    }
  };

  const save = async () => {
    setErrors({});
    try {
      const body = { name, taskId, params, timingType, timingSpec, timezone };
      // An edit takes effect from the next run; the backend reschedules the trigger.
      await (editing ? api.update(editing.id, body) : api.create(body));
      onSaved();
      setName('');
      setPreview(null);
    } catch (e) {
      setErrors((e as ErrorResponse).fieldErrors ?? {});
    }
  };

  const field = (spec: ParamSpec) => {
    const key = `params.${spec.name}`;
    return (
      <div key={spec.name}>
        <label htmlFor={key}>
          {spec.name}
          {spec.required ? ' *' : ''}
        </label>
        <input
          id={key}
          aria-label={spec.name}
          value={String(params[spec.name] ?? '')}
          onChange={(e) => setParams({ ...params, [spec.name]: e.target.value })}
        />
        {errors[key] && <span role="alert">{errors[key]}</span>}
      </div>
    );
  };

  return (
    <section>
      <h2>{editing ? 'Edit schedule' : 'New schedule'}</h2>
      <label htmlFor="name">name</label>
      <input id="name" aria-label="name" value={name} onChange={(e) => setName(e.target.value)} />

      <label htmlFor="task">task</label>
      <select id="task" aria-label="task" value={taskId} onChange={(e) => { setTaskId(e.target.value); setParams({}); }}>
        {tasks.map((t) => (
          <option key={t.id} value={t.id}>{t.displayName}</option>
        ))}
      </select>

      {task?.schema.map(field)}

      <label htmlFor="timingType">timing</label>
      <select id="timingType" aria-label="timing" value={timingType} onChange={(e) => setTimingType(e.target.value)}>
        <option value="CRON">Cron</option>
        <option value="INTERVAL">Interval</option>
        <option value="WEEKLY">Weekly</option>
        <option value="ONE_TIME">One time</option>
      </select>

      <label htmlFor="expression">cron expression</label>
      <input id="expression" aria-label="cron expression" value={expression} onChange={(e) => setExpression(e.target.value)} />
      {errors['timingSpec.expression'] && <span role="alert">{errors['timingSpec.expression']}</span>}

      <label htmlFor="timezone">time zone</label>
      <input id="timezone" aria-label="time zone" value={timezone} onChange={(e) => setTimezone(e.target.value)} />

      <button onClick={showPreview}>Preview next 5 runs</button>
      <button onClick={save}>{editing ? 'Update' : 'Save'}</button>

      {preview && (
        <div>
          <p>{preview.description}</p>
          <ul>
            {preview.runs.map((r) => (
              <li key={r}>{r}</li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}
