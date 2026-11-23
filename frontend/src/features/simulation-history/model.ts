import { monthAt } from '../dashboard/model'

/** FE projection, NOT SCN/RES HTTP DTOs. REVIEW adapters must join validated source data. */
export interface Scope {
  businessId: string
  storeId: string
}
export interface Evaluation {
  resultId: string
  evaluatedAt: string | null
  scenarioVersion: string
  baseMonth: string
  riskResolution: 'DAILY' | 'MONTHLY'
  minimumBalance: number
  minimumBalanceAt: string
  endingBalance: number
}
export interface HistoryPlan {
  scenarioId: string
  name: string
  status: 'DRAFT' | 'SAVED' | 'ACTIVE' | 'ARCHIVED'
  scenarioVersion: string
  baseMonth: string
  savedAt: string
  policyLabel: string
  storedMinimumDelta?: number | null
  stale: boolean
  saved: Evaluation | null
  latest: Evaluation | null
  cards: {
    cardId: string
    title: string
    amount: number | null
    executionMonths: string[]
    completed: boolean | null
  }[]
}
export interface HistorySnapshot extends Scope {
  isSample: boolean
  plans: HistoryPlan[]
  unavailablePlans?: number
}
export type HistoryLoader = (request: Scope & { signal: AbortSignal }) => Promise<HistorySnapshot>
export type ActivatePlan = (
  request: Scope & { scenarioId: string; scenarioVersion: string },
) => Promise<{ scenarioId: string; status: 'ACTIVE' }>

const month = (value: string) => /^\d{4}-(0[1-9]|1[0-2])$/.test(value)
const date = (value: string) =>
  /^\d{4}-\d{2}-\d{2}/.test(value) && Number.isFinite(Date.parse(value))
const instant = (value: string) =>
  date(value) && /T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value)
export function validateHistory(data: HistorySnapshot, scope: Scope) {
  const assert = (ok: unknown) => {
    if (!ok) throw new Error('Invalid history snapshot')
  }
  assert(data.businessId === scope.businessId && data.storeId === scope.storeId)
  assert(typeof data.isSample === 'boolean' && Array.isArray(data.plans))
  assert(data.unavailablePlans === undefined || (Number.isSafeInteger(data.unavailablePlans) && data.unavailablePlans >= 0))
  const ids = new Set<string>()
  assert(data.plans.filter((p) => p.status === 'ACTIVE').length <= 1)
  for (const p of data.plans) {
    assert(p.scenarioId && !ids.has(p.scenarioId))
    ids.add(p.scenarioId)
    assert(p.name.trim().length > 0 && [...p.name].length <= 40 && p.scenarioVersion)
    assert(['DRAFT', 'SAVED', 'ACTIVE', 'ARCHIVED'].includes(p.status))
    assert(month(p.baseMonth) && instant(p.savedAt) && typeof p.stale === 'boolean')
    if (p.status === 'SAVED' || p.status === 'ACTIVE') assert(p.saved)
    for (const e of [p.saved, p.latest])
      if (e) {
        assert(
          e.resultId &&
            e.scenarioVersion &&
            month(e.baseMonth) &&
            (e.evaluatedAt === null || date(e.evaluatedAt)),
        )
        assert(['DAILY', 'MONTHLY'].includes(e.riskResolution))
        assert(Number.isSafeInteger(e.minimumBalance) && Number.isSafeInteger(e.endingBalance))
        assert(e.riskResolution === 'DAILY' ? date(e.minimumBalanceAt) : month(e.minimumBalanceAt))
        assert(
          e.minimumBalanceAt.slice(0, 7) >= e.baseMonth &&
            e.minimumBalanceAt.slice(0, 7) <= monthAt(e.baseMonth, 11),
        )
      }
    const cardIds = new Set<string>()
    for (const c of p.cards) {
      assert(c.cardId && !cardIds.has(c.cardId) && c.title)
      cardIds.add(c.cardId)
      assert(
        (c.amount === null || Number.isSafeInteger(c.amount)) &&
          (c.completed === null || typeof c.completed === 'boolean'),
      )
      assert(new Set(c.executionMonths).size === c.executionMonths.length)
      assert(
        c.executionMonths.every(
          (m) => month(m) && m >= p.baseMonth && m <= monthAt(p.baseMonth, 11),
        ),
      )
    }
  }
}

export const comparable = (p: HistoryPlan) =>
  !!(
    p.saved &&
    p.latest &&
    p.saved.baseMonth === p.latest.baseMonth &&
    p.saved.riskResolution === p.latest.riskResolution &&
    p.saved.scenarioVersion === p.latest.scenarioVersion
  )

export interface SaveTarget extends Scope {
  scenarioId: string
  resultId: string
  ifMatch: string
  runType: 'PREVIEW' | 'FINAL' | 'REEVALUATED'
  isSample: boolean
  stale: boolean
}
export interface SaveReceipt {
  scenarioId: string
  resultId: string
  status: 'SAVED'
}
export type SavePlan = (
  request: Scope & { scenarioId: string; resultId: string; ifMatch: string; name: string },
) => Promise<SaveReceipt>
export function saveBlockReason(t: SaveTarget, connected: boolean) {
  if (t.isSample) return '샘플 결과는 실제로 저장되지 않아요.'
  if (t.runType !== 'FINAL') return '시뮬레이션의 최종 결과만 저장할 수 있어요.'
  if (t.stale) return '계획이나 데이터가 바뀌었어요. 다시 계산한 뒤 저장해 주세요.'
  if (!connected || !t.scenarioId || !t.resultId || !t.ifMatch)
    return '아직 저장 기능이 연결되지 않았어요.'
  return null
}
