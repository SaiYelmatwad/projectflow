import type { Role, Task, TaskStatus, Workflow, WorkflowStatus } from '../api/types'

/** Mirrors the backend rules to shape the UI. The server remains the authority. */
const RANK: Record<Role, number> = { VIEWER: 0, MEMBER: 1, ADMIN: 2, OWNER: 3 }
export const atLeast = (role: Role, required: Role) => RANK[role] >= RANK[required]

export const isEditable = (w: Workflow) => w.status === 'DRAFT' || w.status === 'ACTIVE'

export const TASK_ACTIONS: Record<TaskStatus, { target: TaskStatus; label: string }[]> = {
  BLOCKED: [{ target: 'CANCELLED', label: 'Cancel task' }],
  READY: [{ target: 'IN_PROGRESS', label: 'Start' }, { target: 'CANCELLED', label: 'Cancel task' }],
  IN_PROGRESS: [
    { target: 'COMPLETED', label: 'Complete' },
    { target: 'FAILED', label: 'Mark failed' },
    { target: 'READY', label: 'Release' },
  ],
  FAILED: [{ target: 'READY', label: 'Retry' }, { target: 'CANCELLED', label: 'Cancel task' }],
  COMPLETED: [],
  CANCELLED: [],
}

export const WORKFLOW_ACTIONS: Record<WorkflowStatus, { target: WorkflowStatus; label: string }[]> = {
  DRAFT: [{ target: 'ACTIVE', label: 'Activate' }, { target: 'ARCHIVED', label: 'Archive' }],
  ACTIVE: [{ target: 'COMPLETED', label: 'Mark complete' }, { target: 'ARCHIVED', label: 'Archive' }],
  COMPLETED: [{ target: 'ARCHIVED', label: 'Archive' }],
  ARCHIVED: [],
}

/** Why this user cannot move this task, or null if they can. */
export function transitionBlocker(task: Task, workflow: Workflow, role: Role, userId: string | null) {
  if (!atLeast(role, 'MEMBER')) return 'Viewers cannot change tasks.'
  if (workflow.status !== 'ACTIVE') return 'Tasks can move only while the workflow is active.'
  if (task.assigneeId && task.assigneeId !== userId && !atLeast(role, 'ADMIN'))
    return 'Only the assignee or an admin can move this task.'
  return null
}
