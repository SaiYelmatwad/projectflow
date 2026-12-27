import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '../api/client'
import { api } from '../api/endpoints'
import type { Graph, Role, TaskStatus } from '../api/types'
import { WorkflowPage } from '../pages/WorkflowPage'

vi.mock('../lib/sse', () => ({ subscribe: () => () => {} }))

const task = (id: string, status: TaskStatus) => ({
  id, workflowId: 'w1', title: `Task ${id}`, description: null, status, priority: 0, assigneeId: null, version: 0,
})
const graph: Graph = {
  workflow: { id: 'w1', workspaceId: 's1', name: 'Release', status: 'ACTIVE', version: 0 },
  tasks: [task('a', 'READY'), task('b', 'BLOCKED')],
  edges: [{ predecessorId: 'a', successorId: 'b' }],
}

function open(role: Role = 'MEMBER') {
  vi.spyOn(api, 'workspaces').mockResolvedValue([{ id: 's1', name: 'Team', role }])
  render(
    <MemoryRouter initialEntries={['/workflows/w1']}>
      <Routes><Route path="/workflows/:workflowId" element={<WorkflowPage />} /></Routes>
    </MemoryRouter>,
  )
}

describe('WorkflowPage', () => {
  beforeEach(() => void vi.spyOn(api, 'graph').mockResolvedValue(graph))
  afterEach(cleanup)

  it('shows a loading state', () => {
    vi.spyOn(api, 'graph').mockReturnValue(new Promise(() => {}))
    open()
    expect(screen.getByRole('status').textContent).toContain('Loading workflow')
  })

  it('shows a load error and recovers on retry', async () => {
    vi.spyOn(api, 'graph').mockRejectedValueOnce(new ApiError(500, 'Server exploded')).mockResolvedValue(graph)
    open()
    await screen.findByText('Server exploded')
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    await screen.findByRole('heading', { name: 'Release' })
  })

  it('shows an empty state', async () => {
    vi.spyOn(api, 'graph').mockResolvedValue({ ...graph, tasks: [], edges: [] })
    open()
    await screen.findByText(/No tasks yet/)
  })

  it('gives viewers no way to change anything', async () => {
    open('VIEWER')
    await screen.findByText('You have read-only access.')
    fireEvent.click(screen.getByRole('button', { name: /Task a/ }))
    expect((screen.getByRole('button', { name: 'Start' }) as HTMLButtonElement).disabled).toBe(true)
    expect(screen.queryByRole('button', { name: 'Add task' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Archive' })).toBeNull()
  })

  it('shows the server cycle error', async () => {
    vi.spyOn(api, 'addEdge').mockRejectedValue(new ApiError(409, 'Dependency would create a cycle'))
    open()
    fireEvent.change(await screen.findByLabelText('This task must finish first'), { target: { value: 'b' } })
    fireEvent.change(screen.getByLabelText('Before this task can start'), { target: { value: 'a' } })
    fireEvent.click(screen.getByRole('button', { name: 'Add dependency' }))
    expect((await screen.findByRole('alert')).textContent).toContain('cycle')
  })
})
