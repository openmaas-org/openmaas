/**
 * 资源引用名称异步解析：列表先出，名称后台补，失败保留 ID 降级。
 *
 * 不进入列表请求关键路径；对跨行重复 ID 去重，限制并发并做短期缓存。
 */
import { reactive } from 'vue'
import { getArtifact } from '@/api/artifacts'
import { getBaseModel } from '@/api/baseModels'
import { getDataset } from '@/api/datasets'

export type ReferenceKind = 'artifact' | 'dataset' | 'model'

export interface ReferenceInfo {
  name: string
  status?: string
}

interface ResolveRef {
  kind: ReferenceKind
  id: string
}

const POSITIVE_TTL_MS = 5 * 60 * 1000
const NEGATIVE_TTL_MS = 60 * 1000
const CACHE = new Map<string, { value: ReferenceInfo | null; at: number }>()

function cacheKey(kind: ReferenceKind, id: string): string {
  return `${kind}:${id}`
}

function cached(kind: ReferenceKind, id: string): ReferenceInfo | null | undefined {
  const entry = CACHE.get(cacheKey(kind, id))
  if (!entry) return undefined
  const ttl = entry.value ? POSITIVE_TTL_MS : NEGATIVE_TTL_MS
  if (Date.now() - entry.at > ttl) {
    CACHE.delete(cacheKey(kind, id))
    return undefined
  }
  return entry.value
}

export function useReferenceResolver(concurrency = 4) {
  const labels = reactive<Record<string, ReferenceInfo>>({})
  const failed = reactive<Record<string, boolean>>({})
  const queue: ResolveRef[] = []
  const queued = new Set<string>()
  const running = new Set<string>()
  let active = 0

  function key(item: ResolveRef): string {
    return cacheKey(item.kind, item.id)
  }

  function enqueue(items: ResolveRef[]): void {
    for (const item of items) {
      if (!item.id) continue
      const k = key(item)
      if (labels[k] || queued.has(k) || running.has(k)) continue
      const hit = cached(item.kind, item.id)
      if (hit !== undefined) {
        if (hit) labels[k] = hit
        else failed[k] = true
        continue
      }
      queue.push(item)
      queued.add(k)
    }
    pump()
  }

  async function load(item: ResolveRef): Promise<void> {
    const k = key(item)
    try {
      const info = item.kind === 'artifact'
        ? await getArtifact(item.id)
        : item.kind === 'dataset'
          ? await getDataset(item.id)
          : await getBaseModel(item.id)
      const value: ReferenceInfo = { name: info.name }
      CACHE.set(k, { value, at: Date.now() })
      labels[k] = value
      delete failed[k]
    } catch {
      CACHE.set(k, { value: null, at: Date.now() })
      failed[k] = true
    } finally {
      running.delete(k)
      active -= 1
    }
  }

  function pump(): void {
    while (active < concurrency && queue.length) {
      const item = queue.shift()!
      const k = key(item)
      queued.delete(k)
      running.add(k)
      active += 1
      void load(item)
    }
  }

  function get(kind: ReferenceKind, id?: string): ReferenceInfo | undefined {
    if (!id) return undefined
    return labels[cacheKey(kind, id)] ?? cached(kind, id) ?? undefined
  }

  function isFailed(kind: ReferenceKind, id?: string): boolean {
    return Boolean(id && failed[cacheKey(kind, id)])
  }

  return { enqueue, get, isFailed }
}
