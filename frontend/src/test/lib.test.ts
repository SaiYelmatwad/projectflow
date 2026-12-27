import { describe, expect, it, vi } from 'vitest'
import { refresh } from '../api/client'
import type { Task } from '../api/types'
import { layout } from '../lib/layout'
import { parseSse } from '../lib/sse'

describe('parseSse', () => {
  it('returns complete events and keeps the partial tail', () => {
    const parsed = parseSse(': ping\n\nevent: workflow-changed\ndata: {}\n\nevent: work')
    expect(parsed.events).toEqual(['workflow-changed'])
    expect(parsed.rest).toBe('event: work')
  })
})

describe('layout', () => {
  it('places a task after its longest dependency chain', () => {
    const tasks = ['a', 'b', 'c'].map((id) => ({ id }) as Task)
    const edge = (predecessorId: string, successorId: string) => ({ predecessorId, successorId })
    const { positions } = layout(tasks, [edge('a', 'c'), edge('a', 'b'), edge('b', 'c')])
    expect(positions.get('a')!.x).toBeLessThan(positions.get('b')!.x)
    expect(positions.get('b')!.x).toBeLessThan(positions.get('c')!.x)
  })
})

describe('refresh', () => {
  it('sends one request for concurrent callers', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response(null, { status: 401 }))
    vi.stubGlobal('fetch', fetch)
    expect(await Promise.all([refresh(), refresh(), refresh()])).toEqual([false, false, false])
    expect(fetch).toHaveBeenCalledTimes(1)
  })
})
