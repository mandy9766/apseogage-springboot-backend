import { useEffect, useRef } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  checkedJob,
  scopeKey,
  validScope,
  type JobBinding,
  type JobSnapshot,
  JobReadError,
} from './model'

interface Cursor {
  jobId?: string
  ancestors?: string[]
  retry?: { sourceJobId: string; key: string }
}

function readCursor(key: string, explicitJobId?: string): Cursor {
  try {
    const saved = JSON.parse(sessionStorage.getItem(key) || 'null') as Cursor | null
    const ancestors =
      Array.isArray(saved?.ancestors) &&
      saved.ancestors.every((id) => typeof id === 'string' && id.trim())
        ? saved.ancestors
        : []
    if (
      saved &&
      typeof saved.jobId === 'string' &&
      saved.jobId.trim() &&
      (!explicitJobId || explicitJobId === saved.jobId || ancestors.includes(explicitJobId))
    ) {
      return {
        jobId: saved.jobId,
        ancestors,
        ...(saved.retry?.sourceJobId === saved.jobId &&
        typeof saved.retry.key === 'string' &&
        saved.retry.key.trim()
          ? { retry: saved.retry }
          : {}),
      }
    }
  } catch {
    /* Storage denial/corruption is not proof of server failure. */
  }
  return { jobId: explicitJobId }
}

class RetryStorageError extends Error {}

function writeCursor(key: string, value: Cursor): boolean {
  try {
    sessionStorage.setItem(key, JSON.stringify(value))
    return true
  } catch {
    // Reads may continue in memory; mutations must retain their key across reloads.
    return false
  }
}

/** Mount keyed by scopeKey(scope) + initial jobId. No HTTP or implicit job creation. */
export function useJobStatus({ scope, adapter, jobId, restoreLatest = false }: JobBinding) {
  const client = useQueryClient()
  const key = scopeKey(scope)
  const storageKey = `apseogage:job-cursor:v1:${key}`
  const cursor = useRef<Cursor>(readCursor(storageKey, jobId))
  const restoringLatest = useRef(restoreLatest)
  const queryKey = ['job-status', key, jobId ?? null] as const
  const retryLock = useRef(false)
  const retryController = useRef<AbortController | null>(null)
  useEffect(() => () => retryController.current?.abort(), [])

  const query = useQuery({
    queryKey,
    enabled: validScope(scope),
    queryFn: async ({ signal }) => {
      const id = restoringLatest.current ? undefined : cursor.current.jobId
      const job = id ? await adapter.read(scope, id, signal) : await adapter.restore(scope, signal)
      signal.throwIfAborted()
      if (job !== null) {
        checkedJob(job, scope, id)
        cursor.current = { ...(cursor.current.jobId === job.jobId ? cursor.current : {}), jobId: job.jobId }
        writeCursor(storageKey, cursor.current)
      } else if (id) {
        throw new JobReadError('NOT_FOUND')
      } else if (restoringLatest.current) {
        cursor.current = {}
        writeCursor(storageKey, cursor.current)
      }
      restoringLatest.current = false
      return job
    },
    retry: false,
    staleTime: 0,
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    refetchInterval: (q) =>
      !q.state.error && ['QUEUED', 'RUNNING'].includes(q.state.data?.status ?? '') ? 2000 : false,
  })

  const retry = useMutation({
    retry: false,
    mutationFn: async (original: JobSnapshot) => {
      const controller = new AbortController()
      retryController.current = controller
      // Persist only scoped identifiers and one opaque command key, never job data/tokens.
      const commandKey =
        cursor.current.retry?.sourceJobId === original.jobId
          ? cursor.current.retry.key
          : crypto.randomUUID()
      cursor.current = {
        ...cursor.current,
        jobId: original.jobId,
        retry: { sourceJobId: original.jobId, key: commandKey },
      }
      if (!writeCursor(storageKey, cursor.current)) throw new RetryStorageError()
      const accepted = await adapter.retry(scope, original.jobId, commandKey, controller.signal)
      controller.signal.throwIfAborted()
      checkedJob(accepted.job, scope)
      if (accepted.retryOfJobId !== original.jobId || accepted.job.jobId === original.jobId)
        throw new JobReadError('INVALID_RESPONSE')
      cursor.current = {
        jobId: accepted.job.jobId,
        ancestors: [...new Set([...(cursor.current.ancestors ?? []), original.jobId])],
      }
      writeCursor(storageKey, cursor.current)
      client.setQueryData(queryKey, accepted.job)
      return accepted.job
    },
    onSettled: () => {
      retryLock.current = false
    },
  })

  const forbidden = query.error instanceof JobReadError
  return {
    /** Adopt only a checked response from an explicit, idempotent intake. */
    adopt: (job: JobSnapshot) => {
      checkedJob(job, scope)
      cursor.current = { jobId: job.jobId, ancestors: [] }
      const saved = writeCursor(storageKey, cursor.current)
      client.setQueryData(queryKey, job)
      return saved
    },
    job: forbidden ? null : (query.data ?? null),
    loading: query.isPending || query.isFetching,
    readError: query.error ? ((forbidden ? 'ACCESS' : 'NETWORK') as 'ACCESS' | 'NETWORK') : null,
    retryError: retry.isError
      ? ((retry.error instanceof RetryStorageError ? 'STORAGE' : 'UNCERTAIN') as
          'STORAGE' | 'UNCERTAIN')
      : null,
    retrying: retry.isPending,
    recheck: () => {
      void query.refetch({ cancelRefetch: false })
    },
    retryJob: () => {
      if (
        retryLock.current ||
        query.error ||
        query.isFetching ||
        query.data?.status !== 'FAILED' ||
        !query.data.retryable
      )
        return
      retryLock.current = true
      retry.mutate(query.data)
    },
  }
}
