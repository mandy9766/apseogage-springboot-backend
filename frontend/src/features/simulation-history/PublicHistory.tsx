import { PublicReevaluation } from './PublicReevaluation'
import { activatePublicPlan } from './public-lifecycle-api'
import { useCallback } from 'react'
import { useReadScope } from '@/features/diagnostic-summary/scope'
import { HistoryScreen } from './HistoryScreen'
import { loadPublicHistory } from './public-history-api'
import type { HistoryLoader } from './model'
import { usePublicManagement } from './usePublicManagement'
import { openResult } from '@/features/result-comparison/openResult'
export function PublicHistory({ onNew }: { onNew?: () => void }) {
  const context = useReadScope()
  const scope = context.scope
  const onEdit = useCallback(() => window.location.assign('/#sim-pick'), [])
  const { management, replacementDialog } = usePublicManagement(scope ?? undefined, onEdit)
  const userId = scope?.userId,
    businessId = scope?.businessId,
    storeId = scope?.storeId

  const load = useCallback<HistoryLoader>(
    ({ signal }) => {
      if (!userId || !businessId || !storeId) throw new Error('Missing authorized history scope')
      return loadPublicHistory({ businessId, storeId }, signal)
    },
    [userId, businessId, storeId],
  )
  if (!scope)
    return (
      <div className="sh-state" role="status">
        {context.reason}
        {context.retryScope && (
          <button className="sh-btn" onClick={context.retryScope}>
            다시 불러오기
          </button>
        )}
      </div>
    )
  return (
    <>
      <HistoryScreen
        key={JSON.stringify(context.key)}
        businessId={scope.businessId}
        storeId={scope.storeId}
        load={load}
        management={management}
        activate={({ scenarioId }) => activatePublicPlan(scope, scenarioId)}
        reevaluationView={(plan, onReload) => (
          <PublicReevaluation
            key={JSON.stringify([
              scope.userId,
              plan.scenarioId,
              plan.scenarioVersion,
              plan.saved?.resultId,
            ])}
            scope={scope}
            plan={plan}
            onReload={onReload}
          />
        )}
        onNew={onNew}
        onOpenResult={openResult}
      />
      {replacementDialog}
    </>
  )
}
