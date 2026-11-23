import { useMemo, useState } from 'react'
import { ComparisonPage } from './ComparisonPage'
import { demoComparison, loadSampleComparison } from './sample'
import type { ComparisonLoader } from './model'

/** Temporary sample route. Never a fallback for failed production API requests. */
export function ComparisonPreview() {
  const [mode, setMode] = useState('ready')
  const load = useMemo<ComparisonLoader>(() => {
    if (mode === 'loading') return () => new Promise(() => {})
    if (mode === 'empty') return async () => null
    if (mode === 'error')
      return async () => {
        throw new Error('Sample error')
      }
    if (mode === 'missing')
      return async () => ({
        ...demoComparison,
        historicalMonthly: demoComparison.historicalMonthly.map((row, i) => ({
          ...row,
          netCashFlow: i === 1 ? null : row.netCashFlow,
        })),
      })
    return loadSampleComparison
  }, [mode])
  return (
    <>
      <ComparisonPage
        businessId="demo-business"
        storeId="demo-store"
        resultId="demo-result-01"
        load={load}
      />
      {import.meta.env.DEV && (
        <div className="df-preview-tools">
          <label>
            개발용 비교 상태{' '}
            <select value={mode} onChange={(e) => setMode(e.target.value)}>
              <option value="ready">계획 비교 · 샘플</option>
              <option value="missing">일부 실적 없음</option>
              <option value="loading">로딩</option>
              <option value="empty">결과 없음</option>
              <option value="error">불러오기 실패</option>
            </select>
          </label>
          <span>실제 API 연결 전</span>
        </div>
      )}
    </>
  )
}
