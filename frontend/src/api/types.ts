export type Role = 'VIEWER' | 'MEMBER' | 'ADMIN' | 'OWNER'
export type WorkflowStatus = 'DRAFT' | 'ACTIVE' | 'COMPLETED' | 'ARCHIVED'
export type TaskStatus = 'BLOCKED' | 'READY' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED' | 'CANCELLED'

export interface Workspace { id: string; name: string; role: Role }
export interface Workflow { id: string; workspaceId: string; name: string; status: WorkflowStatus; version: number }
export interface Task {
  id: string
  workflowId: string
  title: string
  description: string | null
  status: TaskStatus
  priority: number
  assigneeId: string | null
  version: number
}
export interface Edge { predecessorId: string; successorId: string }
export interface Graph { workflow: Workflow; tasks: Task[]; edges: Edge[] }
