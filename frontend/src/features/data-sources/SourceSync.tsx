import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import { heldCardApi } from '@/features/held-cards/api'
import { dataSourceApi, type DataSource } from './api'

type Receipt = { key: string; type: 'INITIAL' | 'INCREMENTAL'; jobId?: string }
// Memory-only receipts survive detail collapse and uncertain transport results, never logout.
const receipts = new Map<string, Receipt>()
useSession.subscribe((next, prev) => {
  if (next.user?.userId !== prev.user?.userId || !next.accessToken) receipts.clear()
})
useSelectedBusiness.subscribe((next, prev) => {
  if (next.businessId !== prev.businessId) receipts.clear()
})
type Job = Awaited<ReturnType<typeof heldCardApi.syncJob>>
export function SourceSync({
  businessId,
  userId,
  source,
  disabled,
  onBusy,
  renderLine,
}: {
  businessId: string
  userId: string
  source: DataSource
  disabled: boolean
  onBusy: (busy: boolean) => void
  renderLine: (props: {
    label: string
    note?: ReactNode
    action?: string
    disabled?: boolean
    onAction?: () => void
  }) => ReactNode
}) {
  const cache = useQueryClient()
  const scope = `${userId}:${businessId}:${source.dataSourceId}`
  const running = source.recentSyncJobs?.find((j) => ['QUEUED', 'RUNNING'].includes(j.status))
  const [jobId, setJobId] = useState(receipts.get(scope)?.jobId ?? running?.jobId)
  const [job, setJob] = useState<Job | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [refreshing, setRefreshing] = useState(false)
  const [retry, setRetry] = useState(0)
  const pending = useRef(false)
  const alive = useRef(true)
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])
  const active = !!jobId && (!job || ['QUEUED', 'RUNNING'].includes(job.status))
  useEffect(() => {
    onBusy(busy || active || refreshing)
    return () => onBusy(false)
  }, [busy, active, refreshing, onBusy])
  useEffect(() => {
    if (!jobId) return
    const controller = new AbortController()
    let timer: ReturnType<typeof setTimeout>
    const poll = async () => {
      try {
        const result = await heldCardApi.syncJob(businessId, jobId, controller.signal)
        if (controller.signal.aborted) return
        const matches = result.sources.filter((s) => s.dataSourceId === source.dataSourceId)
        const own = matches[0]
        if (
          result.requestedJobId !== jobId ||
          matches.length !== 1 ||
          !own ||
          (receipts.get(scope)?.jobId === jobId && result.sources.length !== 1)
        )
          throw new Error('Unexpected sync scope')
        setJob({
          ...result,
          status: own.status,
          partial: own.partial,
          processedCount: own.processedCount,
        })
        setError('')
        if (['QUEUED', 'RUNNING'].includes(own.status))
          timer = setTimeout(() => {
            void poll()
          }, 2000)
        else {
          setRefreshing(true)
          await Promise.all([
            cache.invalidateQueries({ queryKey: ['data-sources', userId, businessId] }),
            cache.invalidateQueries({
              queryKey: ['data-source', userId, businessId, source.dataSourceId],
            }),
            cache.invalidateQueries({
              queryKey: ['held-card-approvals', userId, businessId, source.dataSourceId],
            }),
            cache.invalidateQueries({
              queryKey: ['held-card-bills', userId, businessId, source.dataSourceId],
            }),
          ])
          if (controller.signal.aborted) return
          receipts.delete(scope)
          setRefreshing(false)
        }
      } catch {
        if (!controller.signal.aborted)
          setError('수집 상태를 확인하지 못했어요. 새 수집 없이 상태를 다시 확인해 주세요.')
      }
    }
    void poll()
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  }, [jobId, retry, businessId, userId, source.dataSourceId, scope, cache])
  const collect = useCallback(async () => {
    if (pending.current || active || disabled || refreshing) return
    pending.current = true
    setBusy(true)
    setError('')
    const receipt = receipts.get(scope) ?? {
      key: crypto.randomUUID(),
      type:
        source.adapterMode !== 'MOCK' && (source.collectedTo || (source.type === 'HELD_CARD' && source.lastSucceededAt))
          ? 'INCREMENTAL'
          : 'INITIAL',
    }
    receipts.set(scope, receipt)
    try {
      const result = await dataSourceApi.sync(
        businessId,
        source.dataSourceId,
        receipt.type,
        receipt.key,
      )
      if (!alive.current) return
      receipt.jobId = result.jobId
      setJob(null)
      setJobId(result.jobId)
    } catch {
      if (alive.current)
        setError('수집 요청을 확인하지 못했어요. 같은 요청으로 다시 확인해 주세요.')
    } finally {
      pending.current = false
      if (alive.current) setBusy(false)
    }
  }, [
    refreshing,
    active,
    disabled,
    scope,
    source.collectedTo,
    source.type,
    source.adapterMode,
    source.lastSucceededAt,
    source.dataSourceId,
    businessId,
  ])
  const handleAction = useCallback(() => {
    if (active) {
      setError('')
      setRetry((v) => v + 1)
    } else void collect()
  }, [active, collect])
  const terminal = job && !['QUEUED', 'RUNNING'].includes(job.status)
  const summary = terminal
    ? job.status === 'SUCCEEDED'
      ? `${job.processedCount.toLocaleString('ko-KR')}건 ${job.partial ? '일부 수집 · 부족 기간과 오류를 확인해 주세요.' : '수집 완료'}`
      : '수집을 마치지 못했어요. 기존 자료는 보존돼요.'
    : '수집 중이에요. 완료 상태를 확인하고 있어요.'
  return (
    <>
      {jobId && <span role="status">{summary}</span>}
      {error && <span role="alert">{error}</span>}
      {renderLine({
        label: '자료 수집',
        note: '수집 완료는 분석 완료를 뜻하지 않아요. 진단에서 분석 상태를 확인해 주세요.',
        action: active
          ? '수집 상태 다시 확인'
          : receipts.has(scope)
            ? '수집 요청 다시 확인'
            : '지금 받기',
        disabled: disabled || busy || refreshing || (active && !error),
        onAction: handleAction,
      })}
    </>
  )
}
