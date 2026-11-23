import { z } from 'zod'
import { apiFetch } from '@/shared/api/client'
import type { TwinScope } from '@/features/twin/model'

const amount = z.number().int().nonnegative().max(Number.MAX_SAFE_INTEGER)
const signed = z.number().int().min(Number.MIN_SAFE_INTEGER).max(Number.MAX_SAFE_INTEGER)
const date = z.iso.date()
const channel = z.enum(['CARD', 'DELIVERY', 'EASY_PAY'])
const id = (prefix: string) => z.string().regex(new RegExp('^' + prefix + '[A-Za-z0-9]{1,64}$'))
const settlement = z.object({
  settlementId: id('sch_'),
  platform: channel,
  salesDate: date,
  grossSalesAmount: amount,
  feeAmount: amount,
  deductionAmount: amount,
  expectedSettlementAmount: amount,
  expectedSettlementDate: date,
  actualDepositAmount: amount.nullable(),
  actualDepositDate: date.nullable(),
  settlementDiffAmount: signed.nullable(),
  settlementLagDays: signed.nullable(),
  reconciliationStatus: z.enum([
    'PENDING',
    'MATCHED',
    'DELAYED',
    'AMOUNT_MISMATCH',
    'UNMATCHED',
    'PARTIAL',
  ]),
  cashFlowStatus: z.enum(['EXPECTED', 'OBSERVED']),
})
const settlements = z.object({
  content: z.array(settlement),
  summary: z.object({
    expectedTotal: amount,
    depositedTotal: amount,
    unmatchedCount: amount,
    averageLagDays: z.number().finite().nullable(),
  }),
})
const candidate = z.object({
  eventId: id('cfe_'),
  amount,
  occurredAt: z.iso.datetime({ offset: true }),
  score: z.number().min(0).max(1),
  lagDays: signed,
})
const reconciliation = z.object({
  reconciliationId: id('rcn_').nullable(),
  status: z.enum(['MATCHED', 'UNMATCHED']),
  side: z.enum(['EXPECTED', 'DEPOSIT']),
  eventId: id('cfe_'),
  platform: channel.nullable(),
  amount,
  expectedAt: date.nullable(),
  candidateMatches: z.array(candidate),
})
const reconciliations = z.object({ content: z.array(reconciliation) })
const linked = z.object({
  reconciliationId: id('rcn_'),
  status: z.enum(['MATCHED', 'UNMATCHED']),
  diffAmount: signed,
  lagDays: signed,
  twinRebuildRequired: z.boolean(),
})
export type Settlement = z.infer<typeof settlement>
export type Reconciliation = z.infer<typeof reconciliation>
export type Candidate = z.infer<typeof candidate>
export type Linked = z.infer<typeof linked>
export type Filters = { from?: string; to?: string; platform?: z.infer<typeof channel> }
export type LinkInput = { expectedEventId: string; depositEventId: string; reason?: string }
export type Scope = TwinScope
const base = (s: Scope) =>
  `/businesses/${encodeURIComponent(s.businessId)}/stores/${encodeURIComponent(s.storeId)}`
const qs = (values: Record<string, string | undefined>) => {
  const query = new URLSearchParams()
  Object.entries(values).forEach(([key, value]) => {
    if (value) query.set(key, value)
  })
  return query.size ? '?' + query : ''
}
export const settlementApi = {
  async settlements(s: Scope, filters: Filters, signal?: AbortSignal) {
    return settlements.parse(
      await apiFetch(base(s) + '/settlements' + qs(filters), { signal, cache: 'no-store' }),
    )
  },
  async reconciliations(s: Scope, status?: 'MATCHED' | 'UNMATCHED', signal?: AbortSignal) {
    return reconciliations.parse(
      await apiFetch(base(s) + '/reconciliations' + qs({ status }), { signal, cache: 'no-store' }),
    )
  },
  async link(s: Scope, input: LinkInput, key: string, signal?: AbortSignal) {
    return linked.parse(
      await apiFetch(base(s) + '/reconciliations', {
        method: 'POST',
        headers: { 'Idempotency-Key': key },
        body: JSON.stringify(input),
        signal,
        skipAuthRetry: true,
      }),
    )
  },
  async unlink(s: Scope, reconciliationId: string, signal?: AbortSignal) {
    await apiFetch(base(s) + '/reconciliations/' + encodeURIComponent(reconciliationId), {
      method: 'DELETE',
      signal,
      skipAuthRetry: true,
      decodeSuccess: async (response) => {
        if (response.status !== 204) throw new Error('연결 해제 결과를 확인하지 못했어요.')
      },
    })
  },
}
