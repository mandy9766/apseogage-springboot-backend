import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { SimulationShell } from './SimulationShell'
import { ComparisonContent } from './ComparisonContent'
import { validateComparison } from './model'
import type { ComparisonLoader, ComparisonSnapshot } from './model'
import './comparison.css'

type Props = { businessId: string; storeId: string; resultId: string; load: ComparisonLoader }
type LoadState = {
  key: string
  load: ComparisonLoader
  attempt: number
  status: 'loading' | 'ready' | 'error'
  data: ComparisonSnapshot | null
}

export function ComparisonPage({ businessId, storeId, resultId, load }: Props) {
  const key = JSON.stringify([businessId, storeId, resultId])
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState<LoadState>({
    key,
    load,
    attempt,
    status: 'loading',
    data: null,
  })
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
          setState({ key, load, attempt, status: 'error', data: null })
      })
    return () => controller.abort()
  }, [businessId, storeId, resultId, key, load, attempt])
  const current =
    state.key === key && state.load === load && state.attempt === attempt
      ? state
      : { ...state, status: 'loading', data: null }
  const data = current.data
  return (
    <SimulationShell storeName={data?.storeName} active="result" mainId="comparison-main">
      {current.status === 'loading' ? (
        <div className="df-state" role="status">
          <span className="df-loader" aria-hidden="true" />
          <h1>결과를 불러오고 있어요</h1>
          <p>같은 기준의 계획과 기본 예상을 가져옵니다.</p>
        </div>
      ) : current.status === 'error' ? (
        <div className="df-state" role="alert">
          <span className="df-state-icon" aria-hidden="true">
            !
          </span>
          <h1>결과를 불러오지 못했어요</h1>
          <p>연결 상태 또는 비교 결과의 기준 정보를 확인할 수 없어요.</p>
          <button
            type="button"
            className="df-button df-primary"
            onClick={() => setAttempt((v) => v + 1)}
          >
            다시 불러오기
          </button>
        </div>
      ) : !data ? (
        <div className="df-state">
          <span className="df-state-icon" aria-hidden="true">
            ↗
          </span>
          <h1>아직 분석할 결과가 없어요</h1>
          <p>
            하고 싶은 일을 카드로 골라 시뮬레이션을 한 번 돌리면,
            <br />
            앞으로 1년의 흐름을 여기서 비교할 수 있어요.
          </p>
          <Link className="df-button df-primary" to="/scenarios/editor">
            시뮬레이션 시작하기
          </Link>
        </div>
      ) : (
        <ComparisonContent
          key={JSON.stringify([
            data.businessId,
            data.storeId,
            data.plan.id,
            data.scenarioVersion,
            data.plan.basis,
            data.asOf,
          ])}
          data={data}
        />
      )}
    </SimulationShell>
  )
}
