import type { components } from '@/shared/api/schema'
import type { TransactionCategory } from '@/features/transaction-review/model'

export type Planned = components['schemas']['PlannedCashFlowItem']
export type PlannedInput = components['schemas']['PlannedCashFlowRequest']
export type Draft = {
  direction: 'IN' | 'OUT'
  amount: string
  plannedAt: string
  category: TransactionCategory
  description: string
  recurrenceType: 'SINGLE' | 'MONTHLY'
  dayOfMonth: string
  effectiveFrom: string
  effectiveTo: string
}

export const blankDraft = (): Draft => ({
  direction: 'OUT',
  amount: '',
  plannedAt: '',
  category: 'UNKNOWN',
  description: '',
  recurrenceType: 'SINGLE',
  dayOfMonth: '',
  effectiveFrom: '',
  effectiveTo: '',
})
export const draftFrom = (row: Planned): Draft => ({
  direction: row.direction,
  amount: String(row.amount),
  plannedAt: row.plannedAt,
  category: row.category,
  description: row.description ?? '',
  recurrenceType: row.recurrence ? 'MONTHLY' : 'SINGLE',
  dayOfMonth: row.recurrence ? String(row.recurrence.dayOfMonth) : '',
  effectiveFrom: row.recurrence?.effectiveFrom ?? '',
  effectiveTo: row.recurrence?.effectiveTo ?? '',
})
const validDate = (value: string) =>
  /^\d{4}-\d{2}-\d{2}$/.test(value) &&
  !Number.isNaN(Date.parse(`${value}T00:00:00Z`)) &&
  new Date(`${value}T00:00:00Z`).toISOString().slice(0, 10) === value
export function normalizeDraft(draft: Draft): PlannedInput {
  const amount = Number(draft.amount)
  if (!/^\d+$/.test(draft.amount) || !Number.isSafeInteger(amount))
    throw new Error('금액은 0 이상 안전한 정수 원으로 입력해 주세요.')
  if (!validDate(draft.plannedAt)) throw new Error('예정 날짜를 확인해 주세요.')
  if (draft.description.length > 255) throw new Error('설명은 255자 이하로 입력해 주세요.')
  const base: PlannedInput = {
    direction: draft.direction,
    amount,
    plannedAt: draft.plannedAt,
    category: draft.category,
    description: draft.description,
  }
  if (draft.recurrenceType === 'SINGLE') return { ...base, recurrence: null }
  const day = Number(draft.dayOfMonth)
  if (!/^\d+$/.test(draft.dayOfMonth) || !Number.isInteger(day) || day < 1 || day > 31)
    throw new Error('반복일은 1일부터 31일까지 선택해 주세요.')
  const from = draft.effectiveFrom || draft.plannedAt
  if (!validDate(from) || (draft.effectiveTo && !validDate(draft.effectiveTo)))
    throw new Error('반복 날짜를 확인해 주세요.')
  if (draft.effectiveTo && draft.effectiveTo < from)
    throw new Error('종료일은 시작일 이후로 입력해 주세요.')
  return {
    ...base,
    recurrence: {
      frequency: 'MONTHLY',
      interval: 1,
      dayOfMonth: day,
      effectiveFrom: from,
      effectiveTo: draft.effectiveTo || null,
      invalidDayPolicy: 'LAST_CALENDAR_DAY',
    },
  }
}
