import { ApiError } from '@/shared/api'
import { useEffect, useMemo, useRef, useState } from 'react'
import { z } from 'zod'
import { twinApi } from '@/features/twin/api'
import { useJobStatus } from '@/features/job-status/useJobStatus'
import type { ReadScope } from '@/features/diagnostic-summary/api'
import type { HistoryPlan } from './model'
import { reevaluationJobAdapter, submitPublicReevaluation } from './public-lifecycle-api'
const pendingSchema = z.object({
  key: z.string().uuid(),
  twinVersion: z.number().int().positive(),
  jobId: z.string().optional(),
})
type Pending = z.infer<typeof pendingSchema>
type AuthenticatedScope = ReadScope & { userId: string }
export function PublicReevaluation({
  scope,
  plan,
  onReload,
}: {
  scope: AuthenticatedScope
  plan: HistoryPlan
  onReload: () => void
}) {
  const storageKey = `apseogage:res04:v1:${JSON.stringify([scope.userId, scope.businessId, scope.storeId, plan.scenarioId, plan.scenarioVersion, plan.saved?.resultId])}`
  const [pending, setPending] = useState<Pending | null>(() => {
    try {
      return pendingSchema.parse(JSON.parse(sessionStorage.getItem(storageKey) ?? 'null'))
    } catch {
      return null
    }
  })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(false)
  const lock = useRef(false)
  const abort = useRef<AbortController | null>(null)
  useEffect(() => () => abort.current?.abort(), [])
  const save = (next: Pending) => {
    sessionStorage.setItem(storageKey, JSON.stringify(next))
    setPending(next)
  }
  async function submit() {
    if (lock.current || !plan.saved || plan.status !== 'SAVED') return
    lock.current = true
    setBusy(true)
    setError(false)
    const controller = new AbortController()
    abort.current = controller
    try {
      let command = pending
      if (!command) {
        const twin = await twinApi.current(scope, controller.signal)
        controller.signal.throwIfAborted()
        if (!twin.simulationReady || !twin.twinVersion) throw new Error('Twin unavailable')
        command = { key: crypto.randomUUID(), twinVersion: twin.twinVersion }
        save(command)
      }
      const accepted = await submitPublicReevaluation(
        scope,
        {
          scenarioId: plan.scenarioId,
          scenarioVersion: Number(plan.scenarioVersion),
          sourceResultId: plan.saved.resultId,
          twinVersion: command.twinVersion,
        },
        command.key,
        controller.signal,
      )
      controller.signal.throwIfAborted()
      save({ ...command, jobId: accepted.jobId })
    } catch (error) {
      if (!controller.signal.aborted) {
        if (error instanceof ApiError && [400, 404, 409, 422].includes(error.status)) {
          sessionStorage.removeItem(storageKey)
          setPending(null)
        }
        setError(true)
      }
    } finally {
      lock.current = false
      if (!controller.signal.aborted) setBusy(false)
    }
  }
  if (plan.status !== 'SAVED')
    return (
      <div className="sh-refresh">
        <p>
          {plan.status === 'ACTIVE'
            ? '목표 계획은 동의 설정에 따라 자동 재평가 대상이 돼요.'
            : '저장한 계획을 선택해 주세요.'}
        </p>
        <button className="sh-btn" disabled>
          최근 데이터로 다시 계산
        </button>
      </div>
    )
  if (pending?.jobId && plan.saved)
    return (
      <PublicReevaluationProgress
        scope={scope}
        plan={plan}
        pending={pending}
        onReset={() => {
          sessionStorage.removeItem(storageKey)
          setPending(null)
        }}
        onComplete={() => {
          sessionStorage.removeItem(storageKey)
          setPending(null)
          onReload()
        }}
      />
    )
  return (
    <div className="sh-refresh">
      <p>
        {error
          ? '접수 결과를 확인하지 못했어요. 같은 요청으로 다시 확인해 주세요.'
          : '저장 당시 결과를 그대로 두고 최근 데이터로 다시 계산해요.'}
      </p>
      <button className="sh-btn" disabled={busy || !plan.saved} onClick={() => void submit()}>
        {busy ? '접수 확인 중…' : pending ? '같은 요청 접수 확인' : '최근 데이터로 다시 계산'}
      </button>
    </div>
  )
}
function PublicReevaluationProgress({
  scope,
  plan,
  pending,
  onComplete,
  onReset,
}: {
  scope: AuthenticatedScope
  plan: HistoryPlan
  pending: Pending
  onComplete: () => void
  onReset: () => void
}) {
  const sourceResultId = plan.saved!.resultId
  const source = useMemo(
    () => ({
      scenarioId: plan.scenarioId,
      scenarioVersion: Number(plan.scenarioVersion),
      sourceResultId,
      twinVersion: pending.twinVersion,
    }),
    [plan.scenarioId, plan.scenarioVersion, sourceResultId, pending.twinVersion],
  )
  const adapter = useMemo(() => reevaluationJobAdapter(source), [source])
  const job = useJobStatus({
    scope: { ...scope, kind: 'REEVALUATION', contextKey: JSON.stringify([source, pending.key]) },
    adapter,
    jobId: pending.jobId,
  })
  const done = useRef(false)
  useEffect(() => {
    if (!job.readError && job.job?.status === 'SUCCEEDED' && !done.current) {
      done.current = true
      onComplete()
    }
  }, [job.job, job.readError, onComplete])
  return (
    <div className="sh-refresh">
      <p role="status">
        {job.retryError
          ? '다시 시도한 접수 결과를 확인하지 못했어요. 같은 요청으로 다시 확인해 주세요.'
          : job.readError
            ? '재평가 진행 상태를 확인하지 못했어요.'
            : job.job?.status === 'FAILED'
              ? '다시 계산하지 못했어요. 저장한 결과는 그대로 남아 있어요.'
              : job.job?.status === 'CANCELLED'
                ? '계산이 중단됐어요. 저장한 결과는 그대로 남아 있어요.'
                : '최근 데이터로 다시 계산하고 있어요.'}
      </p>
      {job.readError ? (
        <button className="sh-btn" onClick={job.recheck}>
          상태 다시 확인
        </button>
      ) : job.job?.status === 'FAILED' && job.job.retryable ? (
        <button className="sh-btn" disabled={job.retrying} onClick={job.retryJob}>
          같은 조건으로 다시 시도
        </button>
      ) : job.job?.status === 'FAILED' || job.job?.status === 'CANCELLED' ? (
        <button className="sh-btn" onClick={onReset}>
          새 기준으로 다시 계산 준비
        </button>
      ) : (
        <button className="sh-btn" disabled>
          계산 결과 확인 중
        </button>
      )}
    </div>
  )
}
