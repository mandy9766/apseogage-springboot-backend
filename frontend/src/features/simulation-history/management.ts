import { ApiError } from '@/shared/api/client'
import { validateHistory, type HistoryPlan, type HistorySnapshot, type Scope } from './model'

export class ManagementCancelled extends Error {}
export class ManagementPreflightError extends Error {}

/** Internal FE boundary. Never send HistoryPlan projections as SCN HTTP payloads. */
export interface EditorTarget extends Scope {
  userId: string
  scenarioId: string
  scenarioVersion: string
}
export interface RenameReceipt {
  scenarioId: string
  name: string
  scenarioVersion: string
}
export interface CopyReceipt {
  scenarioId: string
  sourceScenarioId: string
  status: 'DRAFT'
  scenarioVersion: string
}
/** Full SCN-03 projection without an invented saved timestamp/result for a DRAFT. */
export type CopiedDraft = Pick<
  HistoryPlan,
  'scenarioId' | 'name' | 'status' | 'scenarioVersion' | 'cards'
>
export interface ManagementBinding extends EditorTarget {
  status: HistoryPlan['status']
  readCopy?: (receipt: CopyReceipt, signal: AbortSignal) => Promise<CopiedDraft>
  /** SCN-03 response ETag; never manufacture it from a displayed version. */
  ifMatch?: string
  rename?: (input: { name: string; ifMatch: string; signal: AbortSignal }) => Promise<RenameReceipt>
  remove?: (signal: AbortSignal) => Promise<void>
  copy?: (input: {
    name: string
    useLatestTwin: false
    signal: AbortSignal
  }) => Promise<CopyReceipt>
  /** Load the full persisted SCN-03 draft before opening the existing editor. */
  openEditor?: (target: EditorTarget, signal: AbortSignal) => Promise<void>
}
export interface ManagementConnection {
  userId: string
  /** Read-only factory for persisted identities and capabilities. No writes or prototype IDs. */
  bind: (plan: Readonly<HistoryPlan>) => ManagementBinding | undefined
}
export type ManagementAction = 'rename' | 'copy' | 'edit' | 'delete'
export type ChangeReceipt =
  | { action: 'rename'; value: RenameReceipt; name: string }
  | { action: 'copy'; value: CopyReceipt; name: string }
  | { action: 'delete' }

export function managementReason(
  action: ManagementAction,
  plan: HistoryPlan,
  sample: boolean,
  scope: Scope,
  userId: string | undefined,
  b: ManagementBinding | undefined,
) {
  if (action === 'delete' && plan.status === 'ACTIVE')
    return '목표 계획은 삭제할 수 없어요. 다른 계획을 목표로 선택한 뒤 확인해 주세요.'
  if (sample) return '샘플 계획은 변경하지 않아요.'
  if (action === 'rename' && plan.status !== 'DRAFT')
    return '지금은 작성 중인 초안만 이름을 바꿀 수 있어요.'
  if ((action === 'copy' || action === 'edit') && plan.status === 'ARCHIVED')
    return '보관된 계획은 복제하거나 편집할 수 없어요.'
  if (action === 'copy' && plan.status === 'DRAFT')
    return '작성 중인 초안은 배치 편집에서 이어서 작성해 주세요.'
  if (
    !b ||
    !userId?.trim() ||
    b.userId !== userId ||
    b.businessId !== scope.businessId ||
    b.storeId !== scope.storeId ||
    b.scenarioId !== plan.scenarioId ||
    b.scenarioVersion !== plan.scenarioVersion ||
    b.status !== plan.status
  )
    return '아직 실제 계획 관리에 연결되지 않았어요.'
  if (action === 'rename' && (!b.rename || !b.ifMatch?.trim()))
    return '이름 변경에 필요한 최신 계획 정보를 아직 확인할 수 없어요.'
  if (action === 'delete' && !b.remove) return '아직 실제 계획 삭제에 연결되지 않았어요.'
  if (
    (action === 'copy' || action === 'edit') &&
    (!b.openEditor || (plan.status !== 'DRAFT' && !b.copy))
  )
    return '아직 실제 초안 편집에 연결되지 않았어요.'
  return ''
}

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b)
const savedSource = ({ latest: _latest, stale: _stale, ...source }: HistoryPlan) => source

/** A delayed CRUD readback must not roll back a newer evaluation already shown locally. */
export function mergeManagementSnapshot(
  previous: HistorySnapshot,
  next: HistorySnapshot,
): HistorySnapshot {
  return {
    ...next,
    plans: next.plans.map((plan) => {
      const old = previous.plans.find((p) => p.scenarioId === plan.scenarioId)
      return old?.latest &&
        old.scenarioVersion === plan.scenarioVersion &&
        old.saved?.resultId === plan.saved?.resultId &&
        (!plan.latest ||
          Date.parse(old.latest.evaluatedAt ?? '') > Date.parse(plan.latest.evaluatedAt ?? ''))
        ? { ...plan, latest: old.latest, stale: old.stale || plan.stale }
        : plan
    }),
  }
}
export function confirmManagementChange(
  next: HistorySnapshot,
  before: HistorySnapshot,
  plan: HistoryPlan,
  receipt: ChangeReceipt,
  copiedDetail?: CopiedDraft,
): CopiedDraft | undefined {
  validateHistory(next, before)
  if (next.isSample) throw new Error('Sample readback')
  const original = next.plans.find((p) => p.scenarioId === plan.scenarioId)
  if (receipt.action === 'delete') {
    if (original) throw new Error('Deletion not confirmed')
    return
  }
  if (receipt.action === 'rename') {
    const r = receipt.value
    if (
      r.scenarioId !== plan.scenarioId ||
      r.name !== receipt.name ||
      !r.scenarioVersion ||
      r.scenarioVersion === plan.scenarioVersion ||
      !original ||
      original.name !== r.name ||
      original.scenarioVersion !== r.scenarioVersion ||
      !same({ ...plan, name: original.name, scenarioVersion: original.scenarioVersion }, original)
    )
      throw new Error('Rename not confirmed')
    return original
  }
  const r = receipt.value
  const listed = next.plans.find((p) => p.scenarioId === r.scenarioId)
  const created = copiedDetail ?? listed
  const oldCardIds = new Set(before.plans.flatMap((p) => p.cards.map((c) => c.cardId)))
  if (
    r.sourceScenarioId !== plan.scenarioId ||
    r.status !== 'DRAFT' ||
    !r.scenarioVersion ||
    before.plans.some((p) => p.scenarioId === r.scenarioId) ||
    !original ||
    !same(savedSource(original), savedSource(plan)) ||
    !created ||
    created.scenarioId !== r.scenarioId ||
    created.status !== 'DRAFT' ||
    created.name !== receipt.name ||
    created.scenarioVersion !== r.scenarioVersion ||
    (!copiedDetail &&
      (!listed ||
        listed.saved !== null ||
        listed.latest !== null ||
        listed.baseMonth !== plan.baseMonth ||
        listed.policyLabel !== plan.policyLabel)) ||
    created.cards.length !== plan.cards.length ||
    created.cards.some((c) => oldCardIds.has(c.cardId))
  )
    throw new Error('Copy not confirmed')
  // Compare visible card values without depending on server ordering. Full effects/constraints
  // still require SCN-03 validation in the real editor adapter.
  const cardValues = (p: CopiedDraft) =>
    p.cards.map((c) => JSON.stringify([c.title, c.amount, [...c.executionMonths].sort()])).sort()
  if (!same(cardValues(created), cardValues(plan))) throw new Error('Copied cards mismatch')
  return created
}

export function isRejectedManagementRequest(error: unknown) {
  return error instanceof ApiError && [400, 401, 403, 404, 409, 422].includes(error.status)
}

export function managementError(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 401) return '로그인이 만료됐어요. 다시 로그인한 뒤 계획을 불러와 주세요.'
    if (error.status === 403 || error.status === 404)
      return '계획에 접근할 수 없어요. 접근 권한이나 삭제 여부를 확인해 주세요.'
    if (error.body.code === 'VERSION_CONFLICT')
      return '계획이 다른 곳에서 변경됐어요. 최신 목록을 불러온 뒤 다시 확인해 주세요.'
    if (error.body.code === 'ACTIVE_SCENARIO_NOT_DELETABLE')
      return '목표 계획으로 적용되어 삭제할 수 없어요. 최신 목록을 확인해 주세요.'
    if (error.body.code === 'ARCHIVED_COPY_NOT_ALLOWED')
      return '보관된 계획은 복제할 수 없어요. 최신 목록을 확인해 주세요.'
    if (error.body.code === 'SCENARIO_DRAFT_LIMIT_EXCEEDED')
      return '작성 중인 초안이 이미 있어요. 시뮬레이션 돌려보기에서 초안을 확인해 주세요.'
  }
  return '처리 결과를 확인하지 못했어요. 중복 요청을 피하려면 목록에서 변경 여부를 먼저 확인해 주세요.'
}
