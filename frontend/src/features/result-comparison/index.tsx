import { ResultReportContent } from './ResultReport'
import { demoAnalysisComparison } from './analysis-sample'
import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useReadScope } from '@/features/diagnostic-summary/scope'
import { SavePlanDialog } from '../simulation-history/SavePlanDialog'
import {
  LATEST_SAVED_RESULT_KEY,
  loadLatestSavedResultId,
} from '../simulation-history/public-history-api'
import { PublicResultReport } from './PublicResultReport'
import styles from './ResultReport.module.css'
import '../dashboard/dashboard.css'
import './comparison.css'
import './analysis.css'

export { ResultReport } from './ResultReport'
export type { ComparisonLoader, ComparisonSnapshot } from './model'

/**
 * 결과 화면이 띄울 결과: 주소의 `?resultId` → (live) 가장 최근에 저장한 계획의 결과 → 샘플.
 * live에서 저장한 계획이 없으면 `onEmpty`를 부른다 (Spec 2026-09-25-result-analysis-latest-saved F-3).
 */
export function PrototypeResultReport({
  onEdit,
  hideTopEdit,
  live = false,
  onEmpty,
}: {
  onEdit?: () => void
  hideTopEdit?: boolean
  live?: boolean
  onEmpty?: () => void
}) {
  const [saveOpen, setSaveOpen] = useState(false)
  const resultId = new URLSearchParams(window.location.search).get('resultId')
  // An explicit result address must never inherit preview numbers or prototype identities.
  if (resultId !== null) return <PublicResultReport resultId={resultId} />
  // 실제 화면에는 샘플 금액을 그리지 않는다 (FR-SIM-019).
  if (live) return <LatestSavedResultReport onEmpty={onEmpty} />
  return (
    <>
      <ResultReportContent
        data={demoAnalysisComparison}
        onEdit={onEdit}
        hideTopEdit={hideTopEdit}
        onSave={() => setSaveOpen(true)}
      />
      <SavePlanDialog
        open={saveOpen}
        onClose={() => setSaveOpen(false)}
        target={{
          businessId: demoAnalysisComparison.businessId,
          storeId: demoAnalysisComparison.storeId,
          scenarioId: '',
          resultId: demoAnalysisComparison.plan.id,
          ifMatch: '',
          runType: demoAnalysisComparison.runType,
          isSample: true,
          stale: false,
        }}
      />
    </>
  )
}

function LatestSavedResultReport({ onEmpty }: { onEmpty?: () => void }) {
  const context = useReadScope()
  const scope = context.scope
  const query = useQuery({
    queryKey: [LATEST_SAVED_RESULT_KEY, ...context.key],
    queryFn: ({ signal }) => loadLatestSavedResultId(scope!, signal),
    enabled: !!scope,
    retry: false,
    refetchOnWindowFocus: false,
  })
  const empty = !!scope && query.isSuccess && query.data === null
  useEffect(() => {
    if (empty) onEmpty?.()
  }, [empty, onEmpty])
  if (scope && query.data) return <PublicResultReport resultId={query.data} />
  const failed = !!context.retryScope || query.isError
  const retry = context.retryScope ?? (query.isError ? () => void query.refetch() : undefined)
  return (
    <div className={`df-app ${styles.root}`}>
      <div className="rc-content">
        <div className="rc-analysis-refresh" role={failed ? 'alert' : 'status'}>
          <p>
            {context.reason ??
              (query.isError
                ? '최근 저장한 결과를 불러오지 못했어요.'
                : empty
                  ? '아직 저장한 계획이 없어요.'
                  : '최근 저장한 결과를 불러오고 있어요.')}
          </p>
          {retry && (
            <button className="rc-action" type="button" onClick={retry} disabled={query.isFetching}>
              다시 불러오기
            </button>
          )}
        </div>
      </div>
    </div>
  )
}
