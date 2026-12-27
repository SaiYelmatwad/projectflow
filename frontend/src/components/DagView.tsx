import type { Edge, Task } from '../api/types'
import { layout, NODE } from '../lib/layout'

export const statusText = (status: string) => status.toLowerCase().replace('_', ' ')

export function DagView({ tasks, edges, selectedId, onSelect }: {
  tasks: Task[]
  edges: Edge[]
  selectedId: string | null
  onSelect: (id: string) => void
}) {
  const { positions, width, height } = layout(tasks, edges)
  const done = new Set(tasks.filter((t) => t.status === 'COMPLETED').map((t) => t.id))

  return (
    <div className="canvas">
      <div style={{ position: 'relative', width, height }}>
        <svg width={width} height={height} aria-hidden="true">
          {edges.map((e) => {
            const from = positions.get(e.predecessorId)
            const to = positions.get(e.successorId)
            if (!from || !to) return null
            const x1 = from.x + NODE.width, y1 = from.y + NODE.height / 2
            const x2 = to.x, y2 = to.y + NODE.height / 2
            const mid = (x1 + x2) / 2
            return (
              <path
                key={`${e.predecessorId}-${e.successorId}`}
                className={done.has(e.predecessorId) ? 'edge met' : 'edge'}
                d={`M${x1},${y1} C${mid},${y1} ${mid},${y2} ${x2},${y2}`}
              />
            )
          })}
        </svg>
        {tasks.map((t) => (
          <button
            key={t.id}
            className={`node ${t.status}`}
            aria-pressed={t.id === selectedId}
            style={{ left: positions.get(t.id)!.x, top: positions.get(t.id)!.y, width: NODE.width, height: NODE.height }}
            onClick={() => onSelect(t.id)}
          >
            <strong title={t.title}>{t.title}</strong>
            <span>{statusText(t.status)}</span>
          </button>
        ))}
      </div>
    </div>
  )
}
