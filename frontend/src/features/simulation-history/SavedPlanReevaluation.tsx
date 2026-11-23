import { useEffect, useMemo, useState } from 'react'
import {
  SimulationExecution,
  type ExecutionControls,
  type SimulationRunBinding,
} from '../job-status/SimulationExecution'
import { scopeKey, validScope } from '../job-status/model'
import { validateComparison, type ComparisonSnapshot } from '../result-comparison/model'
import { ResultReportContent } from '../result-comparison/ResultReport'
import { PlanDialog } from './PlanDialog'
import { validateHistory, type HistoryLoader, type HistoryPlan, type Scope } from './model'

/** Internal FE adapter, not a RES-04 wire DTO. Captures persisted USER_REQUESTED input. */
export interface SavedReevaluationBinding extends Omit<SimulationRunBinding, 'submit'> {
  scenarioId: string
  sourceResultId: string
  submit: (
    key: string,
    signal: AbortSignal,
  ) => Promise<
    Awaited<ReturnType<SimulationRunBinding['submit']>> & {
      scenarioId: string
      sourceResultId: string
    }
  >
}
export interface ReevaluationConnection {
  userId: string
  /** Read-only binding factory; must not create a Job or use prototype IDs as real inputs. */
  bind: (plan: Readonly<HistoryPlan>) => SavedReevaluationBinding | undefined
}
interface Props extends Scope {
  plan: HistoryPlan
  isSample: boolean
  connection?: ReevaluationConnection
  load: HistoryLoader
  onUpdated: (plan: HistoryPlan) => void
}

export function SavedPlanReevaluation(props: Props) {
  const { plan, isSample, connection } = props
  // Parent keys this component by user/store/scenario/source. A latest-result refresh is
  // not a new input and must not recreate loader functions (and restart readback forever).
  const [source] = useState(plan)
  const b = useMemo(
    () =>
      !isSample && plan.status === 'SAVED' && source.saved ? connection?.bind(source) : undefined,
    [isSample, plan.status, source, connection],
  )
  const valid =
    b &&
    validScope(b.scope) &&
    b.scope.kind === 'REEVALUATION' &&
    b.scope.userId === connection?.userId &&
    b.scope.businessId === props.businessId &&
    b.scope.storeId === props.storeId &&
    b.scenarioId === plan.scenarioId &&
    b.sourceResultId === plan.saved?.resultId &&
    b.scenarioVersion === plan.scenarioVersion &&
    b.twinVersion.trim()
  if (!valid || !b) {
    const reason = isSample
      ? '샘플 계획은 다시 계산하지 않아요.'
      : plan.status === 'ACTIVE'
        ? '목표 계획은 새 데이터에 맞춰 자동으로 다시 계산해요.'
        : plan.status !== 'SAVED' || !plan.saved
          ? '계산 결과가 있는 저장한 계획을 선택해 주세요.'
          : '아직 실제 재계산에 연결되지 않았어요. 저장한 결과는 그대로 볼 수 있어요.'
    return (
      <div className="sh-refresh">
        <p>{reason}</p>
        <button className="sh-btn" disabled title={reason}>
          최근 데이터로 다시 계산
        </button>
      </div>
    )
  }
  return (
    <ConnectedReevaluation
      key={JSON.stringify([
        scopeKey(b.scope),
        b.scenarioId,
        b.sourceResultId,
        b.scenarioVersion,
        b.twinVersion,
      ])}
      {...props}
      binding={b}
    />
  )
}

function ConnectedReevaluation({
  binding,
  ...props
}: Props & { binding: SavedReevaluationBinding }) {
  const { submit, scenarioId, sourceResultId } = binding
  const checkedBinding = useMemo<SimulationRunBinding>(
    () => ({
      ...binding,
      submit: async (key, signal) => {
        const receipt = await submit(key, signal)
        if (receipt.scenarioId !== scenarioId || receipt.sourceResultId !== sourceResultId)
          throw new Error('Reevaluation source mismatch')
        return receipt
      },
    }),
    [binding, submit, scenarioId, sourceResultId],
  )
  return (
    <SimulationExecution kind="REEVALUATION" binding={checkedBinding}>
      {(controls) => <ReevaluationContent {...props} binding={binding} controls={controls} />}
    </SimulationExecution>
  )
}

function ReevaluationContent({
  plan,
  load,
  onUpdated,
  businessId,
  storeId,
  binding,
  controls,
}: Props & { binding: SavedReevaluationBinding; controls: ExecutionControls }) {
  // Immutable source for this scope/version; updating latest must not change the comparison source.
  const [source] = useState(plan)
  const [attempt, setAttempt] = useState(0)
  const [showResult, setShowResult] = useState(false)
  const [readback, setReadback] = useState<
    { key: string; state: 'OK'; data: ComparisonSnapshot } | { key: string; state: 'ERROR' }
  >()
  const completed = controls.completedJob
  const resultId = completed?.result?.id
  const jobId = completed?.jobId
  const staleInput = completed?.staleInput ?? false
  const { loadResult, scenarioVersion, twinVersion } = binding
  const readKey = JSON.stringify([jobId, resultId, attempt, staleInput])
  useEffect(() => {
    if (!jobId || !resultId) return
    const controller = new AbortController()
    const request = { businessId, storeId, resultId, signal: controller.signal }
    void Promise.resolve()
      .then(async () => {
        const [data, history] = await Promise.all([
          loadResult(request),
          load({ businessId, storeId, signal: controller.signal }),
        ])
        controller.signal.throwIfAborted()
        if (
          !data ||
          data.isSample !== false ||
          data.runType !== 'REEVALUATED' ||
          data.scenarioVersion !== scenarioVersion ||
          data.plan.basis.twinVersion !== twinVersion
        )
          throw new Error('Reevaluation result mismatch')
        validateComparison(data, request)
        validateHistory(history, { businessId, storeId })
        const next = history.plans.find((p) => p.scenarioId === source.scenarioId)
        const latest = next?.latest
        if (
          history.isSample ||
          !next ||
          next.status !== 'SAVED' ||
          next.scenarioVersion !== source.scenarioVersion ||
          !source.saved ||
          Object.entries(source.saved).some(
            ([key, value]) => next.saved?.[key as keyof typeof source.saved] !== value,
          ) ||
          !latest ||
          latest.resultId !== resultId ||
          latest.scenarioVersion !== scenarioVersion ||
          latest.baseMonth !== data.plan.basis.baseMonth ||
          latest.riskResolution !== data.plan.summary.riskResolution ||
          latest.minimumBalance !== data.plan.summary.minimumBalance ||
          latest.minimumBalanceAt !== data.plan.summary.minimumBalanceAt ||
          latest.endingBalance !== data.plan.monthly[11]!.endingBalance
        )
          throw new Error('History has not confirmed this reevaluation')
        onUpdated({ ...source, latest, stale: next.stale || staleInput })
        setReadback({ key: readKey, state: 'OK', data })
      })
      .catch(() => {
        if (!controller.signal.aborted) setReadback({ key: readKey, state: 'ERROR' })
      })
    return () => controller.abort()
  }, [
    jobId,
    resultId,
    staleInput,
    businessId,
    storeId,
    load,
    loadResult,
    scenarioVersion,
    twinVersion,
    source,
    onUpdated,
    readKey,
  ])
  const finished = readback?.key === readKey ? readback.state : null
  const verifiedResult = readback?.key === readKey && readback.state === 'OK' ? readback.data : null
  return (
    <>
      <div className="sh-refresh">
        <p>
          {plan.stale
            ? '새 데이터가 있어요. 현재 보이는 결과는 이전 계산이에요.'
            : '저장한 계획은 요청할 때 다시 계산해요. 저장 당시 결과는 유지돼요.'}
        </p>
        <button className="sh-btn" disabled={controls.blocked} onClick={controls.start}>
          최근 데이터로 다시 계산
        </button>
      </div>
      {controls.panel}
      {resultId && (
        <div className="sh-refresh">
          <p role={finished === 'ERROR' ? 'alert' : 'status'}>
            {finished === 'OK'
              ? '최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.'
              : finished === 'ERROR'
                ? '계산은 끝났지만 최신 결과를 불러오지 못했어요. 이전 결과를 유지하고 있어요.'
                : '새로 계산한 결과를 확인하고 있어요. 저장 당시 결과는 그대로예요.'}
          </p>
          {finished === 'ERROR' && (
            <button className="sh-btn" onClick={() => setAttempt((v) => v + 1)}>
              최신 결과 다시 불러오기
            </button>
          )}
          {verifiedResult && (
            <button className="sh-btn" onClick={() => setShowResult(true)}>
              계산 결과 보기
            </button>
          )}
        </div>
      )}
      {showResult && verifiedResult && (
        <PlanDialog
          open
          wide
          title={`${plan.name} · 최근 계산 결과`}
          description="재계산한 결과예요. 저장 당시 결과와 목표 계획은 바뀌지 않아요."
          onClose={() => setShowResult(false)}
        >
          <ResultReportContent data={verifiedResult} hideTopEdit />
        </PlanDialog>
      )}
    </>
  )
}
