import { useRef, useState, type FormEvent } from 'react'
import { currentUserId } from '../api/client'
import { api } from '../api/endpoints'
import type { Graph } from '../api/types'

type Run = (action: () => Promise<unknown>) => Promise<boolean>

export function AddTaskForm({ workflowId, busy, run }: { workflowId: string; busy: boolean; run: Run }) {
  // Resubmitting unchanged input reuses the key, so a lost response cannot create a duplicate.
  const key = useRef<string | null>(null)

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const form = e.currentTarget
    const data = new FormData(form)
    const body = {
      title: String(data.get('title')).trim(),
      description: String(data.get('description')).trim() || null,
      priority: Number(data.get('priority')),
      assigneeId: data.get('mine') ? currentUserId() : null,
    }
    key.current ??= crypto.randomUUID()
    if (await run(() => api.createTask(workflowId, body, key.current!))) {
      key.current = null
      form.reset()
    }
  }

  return (
    <form onSubmit={submit} onChange={() => (key.current = null)} className="stack">
      <h2>Add a task</h2>
      <label>Title<input name="title" required maxLength={200} pattern=".*\S.*" /></label>
      <label>Description<textarea name="description" maxLength={5000} rows={2} /></label>
      <label>Priority (0 to 100)<input name="priority" type="number" min={0} max={100} defaultValue={0} required /></label>
      <label className="check"><input name="mine" type="checkbox" />Assign to me</label>
      <button disabled={busy}>Add task</button>
    </form>
  )
}

export function AddEdgeForm({ graph, busy, run }: { graph: Graph; busy: boolean; run: Run }) {
  const [before, setBefore] = useState('')
  const [after, setAfter] = useState('')
  const open = graph.tasks.filter((t) => t.status === 'READY' || t.status === 'BLOCKED')

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (await run(() => api.addEdge(graph.workflow.id, before, after))) {
      setBefore('')
      setAfter('')
    }
  }

  return (
    <form onSubmit={submit} className="stack">
      <h2>Add a dependency</h2>
      <label>
        This task must finish first
        <select value={before} onChange={(e) => setBefore(e.target.value)} required>
          <option value="">Choose a task</option>
          {graph.tasks.map((t) => <option key={t.id} value={t.id}>{t.title}</option>)}
        </select>
      </label>
      <label>
        Before this task can start
        <select value={after} onChange={(e) => setAfter(e.target.value)} required>
          <option value="">Choose a task</option>
          {open.map((t) => <option key={t.id} value={t.id}>{t.title}</option>)}
        </select>
      </label>
      <button disabled={busy}>Add dependency</button>
    </form>
  )
}
