import { request } from './client'
import type { Graph, Role, Task, TaskStatus, Workflow, WorkflowStatus, Workspace } from './types'

export const api = {
  workspaces: () => request<Workspace[]>('/api/workspaces'),
  createWorkspace: (name: string) => request<Workspace>('/api/workspaces', { method: 'POST', body: { name } }),
  setMember: (workspaceId: string, email: string, role: Role) =>
    request<void>(`/api/workspaces/${workspaceId}/members`, { method: 'PUT', body: { email, role } }),

  workflows: (workspaceId: string) => request<Workflow[]>(`/api/workspaces/${workspaceId}/workflows`),
  createWorkflow: (workspaceId: string, name: string) =>
    request<Workflow>(`/api/workspaces/${workspaceId}/workflows`, { method: 'POST', body: { name } }),
  graph: (workflowId: string) => request<Graph>(`/api/workflows/${workflowId}`),
  setWorkflowStatus: (w: Workflow, target: WorkflowStatus) =>
    request<Workflow>(`/api/workflows/${w.id}/status`, { method: 'POST', body: { target, version: w.version } }),

  createTask: (
    workflowId: string,
    body: { title: string; description: string | null; priority: number; assigneeId: string | null },
    idempotencyKey: string,
  ) => request<Task>(`/api/workflows/${workflowId}/tasks`, { method: 'POST', body, idempotencyKey }),
  transition: (task: Task, target: TaskStatus) =>
    request<Task>(`/api/tasks/${task.id}/transitions`, {
      method: 'POST',
      body: { target, version: task.version },
      idempotencyKey: crypto.randomUUID(),
    }),

  addEdge: (workflowId: string, predecessorId: string, successorId: string) =>
    request(`/api/workflows/${workflowId}/edges`, { method: 'POST', body: { predecessorId, successorId } }),
  removeEdge: (workflowId: string, predecessorId: string, successorId: string) =>
    request<void>(
      `/api/workflows/${workflowId}/edges?${new URLSearchParams({ predecessorId, successorId })}`,
      { method: 'DELETE' },
    ),
}
