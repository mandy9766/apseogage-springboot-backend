import { z } from 'zod'

/*
  서버는 default-property-inclusion: non_null 이라 값이 null 인 필드를 아예 내려보내지 않는다.
  그래서 "null 일 수 있는" 필드는 모두 nullish 다 — nullable 만 걸면 키가 없을 때 파싱이 터지고,
  화면은 200 으로 잘 받은 목록을 "불러오지 못했어요" 로 바꿔 버린다 (S15P21A308-473).
*/
import { apiFetch } from '@/shared/api'

const candidateSchema = z.object({ selectionToken: z.string().min(1), expiresAt: z.string(), issuerName: z.string(), cardName: z.string(), numberMasked: z.string(), withdrawalWeekday: z.number().int(), connectedSourceId: z.string().nullish(), connectionStatus: z.string().nullish() })
export type HeldCardCandidate = z.infer<typeof candidateSchema>
const realOrigin = z.object({ provenance: z.literal('EDUCATIONAL_PROVIDER'), datasetVersion: z.null().optional(), manifestHash: z.null().optional() })
const seedOrigin = z.object({ provenance: z.literal('TEST_FIXTURE'), datasetVersion: z.string().min(1), manifestHash: z.string().regex(/^[0-9a-f]{64}$/) })
const candidatesSchema = z.discriminatedUnion('provenance', [realOrigin.extend({ cards: z.array(candidateSchema) }), seedOrigin.extend({ cards: z.array(candidateSchema) })])
const connectionSchema = z.object({ dataSourceId: z.string().min(1), type: z.literal('HELD_CARD'), nextAction: z.literal('INITIAL_SYNC') })
const syncStateSchema = z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED'])
const syncIntakeSchema = z.object({ jobId: z.string(), requestId: z.string(), type: z.enum(['INITIAL_SYNC', 'INCREMENTAL_SYNC']), status: syncStateSchema, acceptedAt: z.string() })
const syncStatusSchema = z.object({
  jobId: z.string(), requestedJobId: z.string(), type: z.enum(['INITIAL_SYNC', 'INCREMENTAL_SYNC']),
  status: syncStateSchema, partial: z.boolean(), acceptedAt: z.string(), completedAt: z.string().nullable().optional(),
  processedCount: z.number().int().nonnegative(),
  sources: z.array(z.object({ dataSourceId: z.string(), status: syncStateSchema, partial: z.boolean(), processedCount: z.number().int().nonnegative(), errorCode: z.string().nullable().optional(), retriable: z.boolean() })),
})
const transactionSchema = z.object({ transactionId: z.string(), date: z.string(), time: z.string(), merchantName: z.string().nullish(), categoryName: z.string().nullish(), amount: z.number().int().nonnegative(), status: z.string(), billed: z.boolean(), paymentStatus: z.string() })
const billSchema = z.object({ month: z.string(), week: z.number().int(), billingDate: z.string(), totalAmount: z.number().int().nonnegative(), status: z.string(), paymentDate: z.string().nullish(), paymentTime: z.string().nullish() })
const pageSchema = <T extends z.ZodType>(item: T) => {
  const fields = { dataSourceId: z.string(), items: z.array(item), page: z.number().int().nonnegative(), size: z.number().int().positive(), totalElements: z.number().int().nonnegative(), coverageStatus: z.literal('UNKNOWN'), analysisApplied: z.literal(false) }
  return z.discriminatedUnion('provenance', [realOrigin.extend(fields), seedOrigin.extend(fields)])
}
export type HeldCardPageOptions = { page?: number; from?: string; to?: string }
const query = (options?: HeldCardPageOptions) => {
  const params = new URLSearchParams()
  if (options?.page) params.set('page', String(options.page))
  if (options?.from) params.set('from', options.from)
  if (options?.to) params.set('to', options.to)
  return params.size ? `?${params}` : ''
}
const root = (businessId: string) => `/businesses/${encodeURIComponent(businessId)}`
export const seedPartialNotice = (job: { status: string; partial: boolean; processedCount: number }, isSeed: boolean): string | null =>
  isSeed && job.status === 'SUCCEEDED' && job.partial && job.processedCount > 0
    ? `테스트 카드의 일부 자료 ${job.processedCount}건을 받았어요. 전체 기간 수집은 아니며, 누락 구간은 마이페이지에서 확인해 주세요.`
    : null
export const heldCardApi = {
  candidates: async (businessId: string, signal: AbortSignal) => candidatesSchema.parse(await apiFetch<unknown>(`${root(businessId)}/held-cards`, { signal })),
  connect: async (businessId: string, selectionToken: string, key: string, disconnectedSourceId?: string | null) => connectionSchema.parse(await apiFetch<unknown>(disconnectedSourceId ? `${root(businessId)}/data-sources/${encodeURIComponent(disconnectedSourceId)}/held-card-reconnection` : `${root(businessId)}/held-card-connections`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ selectionToken }) })),
  sync: async (businessId: string, sourceId: string, key: string) => syncIntakeSchema.parse(await apiFetch<unknown>(`${root(businessId)}/sync-jobs`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ syncType: 'INITIAL', dataSourceIds: [sourceId] }) })),
  syncJob: async (businessId: string, jobId: string, signal: AbortSignal) => syncStatusSchema.parse(await apiFetch<unknown>(`${root(businessId)}/sync-jobs/${encodeURIComponent(jobId)}`, { signal })),
  transactions: async (businessId: string, sourceId: string, signal: AbortSignal, options?: HeldCardPageOptions) => pageSchema(transactionSchema).parse(await apiFetch<unknown>(`${root(businessId)}/data-sources/${encodeURIComponent(sourceId)}/held-card-transactions${query(options)}`, { signal })),
  bills: async (businessId: string, sourceId: string, signal: AbortSignal, options?: HeldCardPageOptions) => pageSchema(billSchema).parse(await apiFetch<unknown>(`${root(businessId)}/data-sources/${encodeURIComponent(sourceId)}/held-card-bills${query(options)}`, { signal })),
}
