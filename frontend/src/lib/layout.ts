import type { Edge, Task } from '../api/types'

export const NODE = { width: 190, height: 68, gapX: 64, gapY: 20 }

/** Layered layout: a task's column is the length of its longest dependency chain. O(V+E). */
export function layout(tasks: Task[], edges: Edge[]) {
  const pending = new Map(tasks.map((t) => [t.id, 0]))
  const next = new Map<string, string[]>()
  const known = edges.filter((e) => pending.has(e.predecessorId) && pending.has(e.successorId))
  for (const e of known) {
    pending.set(e.successorId, pending.get(e.successorId)! + 1)
    next.set(e.predecessorId, [...(next.get(e.predecessorId) ?? []), e.successorId])
  }

  const depth = new Map<string, number>()
  const queue = tasks.filter((t) => pending.get(t.id) === 0).map((t) => t.id)
  for (let i = 0; i < queue.length; i++) {
    const id = queue[i]
    for (const successor of next.get(id) ?? []) {
      depth.set(successor, Math.max(depth.get(successor) ?? 0, (depth.get(id) ?? 0) + 1))
      pending.set(successor, pending.get(successor)! - 1)
      if (pending.get(successor) === 0) queue.push(successor)
    }
  }

  const rows: number[] = []
  const positions = new Map<string, { x: number; y: number }>()
  for (const t of tasks) {
    const column = depth.get(t.id) ?? 0
    const row = rows[column] ?? 0
    rows[column] = row + 1
    positions.set(t.id, { x: column * (NODE.width + NODE.gapX), y: row * (NODE.height + NODE.gapY) })
  }
  const width = Math.max(1, rows.length) * (NODE.width + NODE.gapX) - NODE.gapX
  const height = Math.max(1, ...Array.from(rows, (r) => r ?? 0)) * (NODE.height + NODE.gapY) - NODE.gapY
  return { positions, width, height }
}
