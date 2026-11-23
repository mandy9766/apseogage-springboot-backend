import { z } from 'zod'
import { apiFetch } from '@/shared/api/client'
import { transactionCategories, type Scope } from '@/features/transaction-review/model'
import type { Planned, PlannedInput } from './model'

const date = z.iso.date()
const recurrence = z.object({
  frequency: z.literal('MONTHLY'),
  interval: z.literal(1),
  dayOfMonth: z.number().int().min(1).max(31),
  effectiveFrom: date,
  effectiveTo: date.nullable().optional(),
  invalidDayPolicy: z.literal('LAST_CALENDAR_DAY'),
})
const item = z.object({
  plannedId: z.string().startsWith('cfe_'),
  direction: z.enum(['IN', 'OUT']),
  amount: z.number().int().nonnegative().safe(),
  plannedAt: date,
  category: z.enum(transactionCategories),
  description: z.string().nullable().optional(),
  flowStatus: z.literal('PLANNED'),
  recurrence: recurrence.nullable().optional(),
  excluded: z.boolean(),
  createdAt: z.iso.datetime({ offset: true }),
  updatedAt: z.iso.datetime({ offset: true }),
})
const base = (scope: Scope) =>
  `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/planned-cashflows`
const path = (scope: Scope, id: string) => `${base(scope)}/${encodeURIComponent(id)}`
export const plannedCashFlowApi = {
  async list(scope: Scope, signal?: AbortSignal): Promise<Planned[]> {
    return z.array(item).parse(await apiFetch(base(scope), { signal }))
  },
  async get(scope: Scope, id: string, signal?: AbortSignal): Promise<Planned> {
    return item.parse(await apiFetch(path(scope, id), { signal }))
  },
  async create(scope: Scope, input: PlannedInput, key: string): Promise<Planned> {
    return item.parse(
      await apiFetch(base(scope), {
        method: 'POST',
        body: JSON.stringify(input),
        headers: { 'Idempotency-Key': key },
        skipAuthRetry: true,
      }),
    )
  },
  async update(scope: Scope, id: string, input: PlannedInput): Promise<Planned> {
    return item.parse(
      await apiFetch(path(scope, id), {
        method: 'PATCH',
        body: JSON.stringify(input),
        skipAuthRetry: true,
      }),
    )
  },
  async remove(scope: Scope, id: string): Promise<void> {
    await apiFetch(path(scope, id), { method: 'DELETE', skipAuthRetry: true })
  },
}
