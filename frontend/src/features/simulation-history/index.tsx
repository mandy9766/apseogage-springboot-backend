import { PublicHistory } from './PublicHistory'
import { HistoryScreen } from './HistoryScreen'
import { demoHistory, loadSampleHistory, loadSampleHistoryResult } from './sample'

export { HistoryScreen } from './HistoryScreen'
export type { ManagementConnection, ManagementBinding, EditorTarget } from './management'
export type { ReevaluationConnection, SavedReevaluationBinding } from './SavedPlanReevaluation'
export { SavePlanDialog } from './SavePlanDialog'
export type { HistoryLoader, HistorySnapshot, SavePlan, SaveTarget, ActivatePlan } from './model'

export function PrototypeHistory({ onNew, live = true }: { onNew?: () => void; live?: boolean }) {
  if (live) return <PublicHistory onNew={onNew} />
  return (
    <HistoryScreen
      businessId={demoHistory.businessId}
      storeId={demoHistory.storeId}
      load={loadSampleHistory}
      loadResult={loadSampleHistoryResult}
      onNew={onNew}
    />
  )
}
