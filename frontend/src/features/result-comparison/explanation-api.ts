import { z } from 'zod'
import { apiFetch, type components } from '@/shared/api'
import type { ReadScope } from '@/features/diagnostic-summary/api'

type GeneratedExplanation = components['schemas']['AiResultExplanationResponse']
// 계약은 dataSyncedAt 을 필수로 두지만 운영 응답은 null 이다. 화면이 받는 모양은 null 을 허용한다.
export type ResultExplanation = Omit<GeneratedExplanation, 'basis'> & {
  basis: Omit<GeneratedExplanation['basis'], 'dataSyncedAt'> & { dataSyncedAt: string | null }
}
export const isPublicResultId = (value: string) => /^res_[0-7][0-9A-HJKMNP-TV-Z]{25}$/.test(value)
const integer = z.number().int().refine(Number.isSafeInteger)
const explanationSchema = z.object({
  resultId: z.string(),
  explanationStatus: z.enum(['VERIFIED', 'DISCARDED', 'UNAVAILABLE']),
  // Simulation's NON_NULL serializer omits these declared nullable fields.
  when: z.string().nullable().default(null),
  howMuch: z.string().nullable().default(null),
  whatIf: z.string().nullable().default(null),
  why: z.array(
    z.object({
      cardId: z.string().nullable().default(null),
      label: z.string(),
      impactAmount: integer,
      share: z.number().min(0).max(1),
    }),
  ),
  basis: z.object({
    twinVersion: integer.nonnegative(),
    scenarioVersion: integer.nonnegative().nullable().default(null),
    engineVersion: z.string(),
    // 운영의 simulation_result.source_synced_at 은 채워지지 않아 null 로 온다 (2026-09-26 운영 886건 전부).
    // 기준 시각 한 줄 때문에 검증된 설명 전체를 버리지 않는다 — 없으면 그 줄만 숨긴다.
    dataSyncedAt: z.string().refine((value) => Number.isFinite(Date.parse(value))).nullable().default(null),
    assumptions: z.array(z.string()),
  }),
  verification: z.object({
    checkedFigures: integer.nonnegative(),
    mismatchCount: integer.nonnegative(),
  }),
  limitations: z.array(z.string()),
  notice: z.string().nullable().default(null),
})
export async function loadResultExplanation(
  scope: ReadScope,
  resultId: string,
  signal: AbortSignal,
): Promise<ResultExplanation> {
  if (!isPublicResultId(resultId)) throw new Error('Invalid result ID')
  const path = `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/simulation-results/${encodeURIComponent(resultId)}/explanation`
  const result = explanationSchema.parse(await apiFetch<ResultExplanation>(path, { signal }))
  if (result.resultId !== resultId) throw new Error('Result scope mismatch')
  return result
}
