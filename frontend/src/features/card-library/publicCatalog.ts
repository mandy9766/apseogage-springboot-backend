import { useQuery } from '@tanstack/react-query'
import { z } from 'zod'
import { useSession } from '@/features/auth'
import { apiFetch } from '@/shared/api'
import type { components } from '@/shared/api/schema'

/** Public CARD-01 DTO. Never narrow this to the prototype's resolved preset model. */
export type PublicCardPreset = components['schemas']['CardPreset'] & { actionType?: string | null }
const amount = z.number().int().nonnegative().safe().nullable()
const directInput = z.object({
  effectType: z.string(), valueUnit: z.string(),
  amountBasis: z.enum(['TOTAL', 'MONTHLY', 'PER_EXECUTION', 'UNRESOLVED']),
  direction: z.enum(['INCREASE', 'DECREASE', 'NONE']), rateBasis: z.string().nullable(),
  required: z.boolean(), min: amount, max: amount, defaultValue: z.null(),
})
const presetSchema: z.ZodType<PublicCardPreset> = z.object({
  presetId: z.string().min(1), actionType: z.string().min(1).nullish(), title: z.string().min(1), icon: z.string(),
  category: z.enum(['STAFF', 'FACILITY', 'MARKETING', 'FINANCE', 'OPERATION', 'EXTERNAL']),
  kind: z.enum(['DECISION', 'SHOCK']), directInputSchema: directInput,
  effectSchemas: z.array(z.object({
    effectRole: z.enum(['DIRECT', 'BUTTERFLY']), effectType: z.string(), required: z.boolean(),
    valueModes: z.array(z.literal('DIRECT')), valueUnit: z.string(),
    rateBasis: z.string().nullable().optional(),
  })),
  scheduleSchema: z.object({
    modes: z.array(z.enum(['USER_SELECTED', 'AUTO_PLACED'])), monthFormat: z.literal('YYYY-MM'),
    nonContiguousAllowed: z.boolean(),
    runDurationMonths: z.object({ min: z.number().int().min(1), max: z.number().int().max(12) }),
  }),
  relatedPresetIds: z.array(z.string()), conflictPresetIds: z.array(z.string()),
})
const pageSchema = z.object({
  content: z.array(presetSchema),
  page: z.object({
    number: z.number().int().nonnegative(), size: z.number().int().positive(),
    totalElements: z.number().int().nonnegative(), totalPages: z.number().int().nonnegative(),
  }),
})

async function loadCatalog(userId: string, signal: AbortSignal): Promise<PublicCardPreset[]> {
  const result: PublicCardPreset[] = []
  let totalPages = 1
  let totalElements: number | undefined
  for (let page = 0; page < totalPages; page++) {
    signal.throwIfAborted()
    if (useSession.getState().user?.userId !== userId) throw new DOMException('User changed', 'AbortError')
    const reply = pageSchema.parse(await apiFetch<unknown>(
      `/card-presets?category=ALL&page=${page}&size=100`, { signal },
    ))
    signal.throwIfAborted()
    if (useSession.getState().user?.userId !== userId) throw new DOMException('User changed', 'AbortError')
    if (reply.page.number !== page || (page > 0 && (reply.page.totalPages !== totalPages || reply.page.totalElements !== totalElements)))
      throw new Error('Card catalog changed while loading')
    totalPages = reply.page.totalPages
    totalElements = reply.page.totalElements
    if (page + 1 < totalPages && reply.content.length === 0) throw new Error('Empty catalog page')
    result.push(...reply.content)
  }
  if (result.length !== totalElements || new Set(result.map((p) => p.presetId)).size !== result.length)
    throw new Error('Incomplete card catalog')
  return result.filter((preset) => preset.directInputSchema.effectType !== 'SETTLEMENT_DELAY')
}

export function usePublicCardCatalog(userId: string) {
  return useQuery({
    queryKey: ['card-presets', userId],
    queryFn: ({ signal }) => loadCatalog(userId, signal),
    retry: false,
    staleTime: 0,
    gcTime: 0,
  })
}

export function publicPresetDisplay(preset: PublicCardPreset) {
  const schema = preset.directInputSchema
  const unit = { TOTAL: '총액', MONTHLY: '매월', PER_EXECUTION: '회차당', UNRESOLVED: '기준 미확정' }[schema.amountBasis]
  const moneyType = ['ONE_TIME_EXPENSE', 'RECURRING_EXPENSE', 'ONE_TIME_INCOME', 'RECURRING_INCOME'].includes(schema.effectType)
  const rateType = schema.valueUnit === 'RATE' && (schema.effectType === 'REVENUE_RATE_CHANGE' && schema.rateBasis === 'BASELINE_REVENUE' || schema.effectType === 'EXPENSE_RATE_CHANGE' && schema.rateBasis === 'BASELINE_OPERATING_EXPENSE')
  const editable = (schema.valueUnit === 'KRW' && moneyType || rateType) && schema.amountBasis !== 'UNRESOLVED'
    && schema.direction !== 'NONE' && schema.min !== null && (rateType && schema.max === null || schema.max !== null && schema.min <= schema.max)
  const outflow = (schema.effectType.endsWith('_EXPENSE') || schema.effectType === 'EXPENSE_RATE_CHANGE')
    ? schema.direction === 'INCREASE' : schema.direction === 'DECREASE'
  const placeholder = schema.valueUnit === 'RATE' ? '% —' : schema.valueUnit === 'DAY' ? '일 —' : '입력 기준 확인 필요'
  return { unit, editable, outflow, placeholder }
}
