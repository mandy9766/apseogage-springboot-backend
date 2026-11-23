import { useEffect, useState } from 'react'
import { ComparisonContent } from './ComparisonContent'
import { validateComparison } from './model'
import type { ComparisonLoader, ComparisonSnapshot } from './model'
import '../dashboard/dashboard.css'
import './comparison.css'
import styles from './ResultReport.module.css'

type Navigation = { onEdit?: () => void; hideTopEdit?: boolean; onSave?: () => void }
type Props = Navigation & {
  businessId: string
  storeId: string
  resultId: string
  load: ComparisonLoader
}
type LoadState = {
  key: string
  load: ComparisonLoader
  attempt: number
  status: 'ready' | 'error'
  data: ComparisonSnapshot | null
}

/** SIM-02 is REVIEW: consumers inject an adapter, never a made-up HTTP contract. */
export function ResultReport({ businessId, storeId, resultId, load, ...navigation }: Props) {
  const key = JSON.stringify([businessId, storeId, resultId])
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState<LoadState | null>(null)
  useEffect(() => {
    const controller = new AbortController()
    const request = { businessId, storeId, resultId, signal: controller.signal }
    Promise.resolve()
      .then(() => load(request))
      .then((data) => {
        if (controller.signal.aborted) return
        if (data) validateComparison(data, request)
        setState({ key, load, attempt, status: 'ready', data })
      })
      .catch(() => {
        if (!controller.signal.aborted)
          setState((previous) => ({
            key,
            load,
            attempt,
            status: 'error',
            data: previous?.key === key && previous.load === load ? previous.data : null,
          }))
      })
    return () => controller.abort()
  }, [businessId, storeId, resultId, key, load, attempt])
  const current = state?.key === key && state.load === load ? state : null
  const refreshing = current !== null && current.attempt !== attempt
  if (!current || (!current.data && refreshing))
    return (
      <div className={styles.state} role="status">
        <h1>결과를 불러오고 있어요</h1>
        <p>같은 기준의 계획과 기본 예상을 가져옵니다.</p>
      </div>
    )
  if (current.status === 'error' && !current.data)
    return (
      <div className={styles.state} role="alert">
        <h1>결과를 불러오지 못했어요</h1>
        <p>연결 상태 또는 결과의 기준 정보를 확인할 수 없어요.</p>
        <button type="button" onClick={() => setAttempt((v) => v + 1)}>
          다시 불러오기
        </button>
      </div>
    )
  if (!current.data)
    return (
      <div className={styles.state}>
        <h1>아직 분석할 결과가 없어요</h1>
        <p>시뮬레이션이 완료된 뒤 결과를 확인할 수 있어요.</p>
      </div>
    )
  return (
    <ResultReportContent
      data={current.data}
      {...navigation}
      onRetryAnalysis={refreshing ? undefined : () => setAttempt((v) => v + 1)}
      analysisRefreshState={
        refreshing ? 'loading' : current.status === 'error' ? 'error' : undefined
      }
    />
  )
}

/** One immutable result snapshot feeds every visible section, including the FE-009 table. */
export function ResultReportContent({
  data,
  ...navigation
}: Navigation & {
  data: ComparisonSnapshot
  onRetryAnalysis?: () => void
  analysisRefreshState?: 'loading' | 'error'
}) {
  const key = JSON.stringify([
    data.businessId,
    data.storeId,
    data.plan.id,
    data.scenarioVersion,
    data.plan.basis,
    data.asOf,
  ])
  return (
    <div className={`df-app ${styles.root}`}>
      <ComparisonContent key={key} data={data} embedded {...navigation} />
    </div>
  )
}
