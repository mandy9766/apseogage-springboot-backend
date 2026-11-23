import { useMemo, useState } from 'react'
import { DashboardPage } from './DashboardPage'
import type { DashboardLoader } from './model'
import { demoDashboard, loadSampleDashboard } from './sample'

/** Temporary sample entry until Auth's store context and DASH-01 are connected. */
export function DashboardPreview() {
  const [mode, setMode] = useState('active')
  const [retry, setRetry] = useState(0)
  const load = useMemo<DashboardLoader>(() => {
    if (mode === 'empty') return async () => null
    if (mode === 'error')
      return async () => {
        throw new Error('Preview error')
      }
    if (mode === 'loading') return () => new Promise(() => {})
    if (mode === 'baseline')
      return async () => ({
        ...demoDashboard,
        planSchedule: [],
        result: { ...demoDashboard.result, type: 'BASELINE', label: '기본 예상' },
      })
    return loadSampleDashboard
  }, [mode])
  return (
    <>
      <DashboardPage key={retry} businessId="demo-business" storeId="demo-store" load={load} />
      {import.meta.env.DEV && (
        <div className="df-preview-tools">
          <label>
            개발용 상태 미리보기{' '}
            <select value={mode} onChange={(e) => setMode(e.target.value)}>
              <option value="active">적용 계획 · 샘플</option>
              <option value="baseline">기본 예상 · 샘플</option>
              <option value="loading">로딩</option>
              <option value="empty">데이터 없음</option>
              <option value="error">불러오기 실패</option>
            </select>
          </label>
          <button type="button" onClick={() => setRetry((v) => v + 1)}>
            새로 불러오기
          </button>
          <span>실제 API 연결 전</span>
        </div>
      )}
    </>
  )
}
