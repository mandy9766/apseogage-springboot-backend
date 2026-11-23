import { z } from 'zod'
import { apiFetch } from '@/shared/api'

/** DS-01/03 projection from the Financial contract; validate before showing server data. */
const dataSourceSchema = z.object({
  dataSourceId: z.string().min(1),
  type: z.enum([
    'BANK_ACCOUNT',
    'POS',
    'CARD_SETTLEMENT',
    'DELIVERY_SETTLEMENT',
    'LOAN',
    'HELD_CARD',
  ]),
  status: z.enum(['CONNECTING', 'CONNECTED', 'PARTIAL', 'FAILED', 'DISCONNECTED']),
  adapterMode: z.enum(['REAL', 'MOCK', 'FILE']),
  seedVersion: z.string().nullish(),
  displayName: z.string(),
  accountNumberMasked: z.string().nullish(),
  currentBalance: z.number().int().nullish(),
  collectedFrom: z.string().nullish(),
  collectedTo: z.string().nullish(),
  collectionGaps: z.array(z.object({ from: z.string(), to: z.string(), reason: z.string() })),
  transactionCount: z.number().int().nonnegative(),
  lastSucceededAt: z.string().nullish(),
  error: z.object({ code: z.string(), message: z.string(), hint: z.string().nullish() }).nullish(),
  recentSyncJobs: z
    .array(
      z.object({
        jobId: z.string(),
        type: z.string(),
        status: z.string(),
        processedCount: z.number().int().nonnegative(),
        finishedAt: z.string().nullish(),
      }),
    )
    .nullish(),
})
export type DataSource = z.infer<typeof dataSourceSchema>
const listSchema = z.object({ sources: z.array(dataSourceSchema) })
export const dataSourceApi = {
  sync: async (
    businessId: string,
    sourceId: string,
    syncType: 'INITIAL' | 'INCREMENTAL',
    key: string,
  ) =>
    z
      .object({
        jobId: z.string().min(1),
        status: z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']),
      })
      .parse(
        await apiFetch<unknown>(`/businesses/${encodeURIComponent(businessId)}/sync-jobs`, {
          method: 'POST',
          headers: { 'Idempotency-Key': key },
          body: JSON.stringify({ syncType, dataSourceIds: [sourceId] }),
        }),
      ),
  disconnect: async (businessId: string, sourceId: string) => {
    const result = z
      .object({
        dataSourceId: z.string(),
        status: z.literal('DISCONNECTED'),
        credentialRevoked: z.boolean(),
        dataRetention: z.object({
          keptTransactions: z.number().int().nonnegative(),
          affectedFeatures: z.array(z.string()),
          policy: z.string(),
        }),
      })
      .parse(
        await apiFetch<unknown>(
          `/businesses/${encodeURIComponent(businessId)}/data-sources/${encodeURIComponent(sourceId)}?keepData=true`,
          { method: 'DELETE' },
        ),
      )
    if (result.dataSourceId !== sourceId) throw new Error('Invalid disconnect response')
    return result
  },
  list: async (businessId: string, signal: AbortSignal) =>
    listSchema.parse(
      await apiFetch<unknown>(`/businesses/${encodeURIComponent(businessId)}/data-sources`, {
        signal,
      }),
    ),
  detail: async (
    businessId: string,
    sourceId: string,
    signal: AbortSignal,
  ): Promise<DataSource> => {
    const source = dataSourceSchema.parse(
      await apiFetch<unknown>(
        `/businesses/${encodeURIComponent(businessId)}/data-sources/${encodeURIComponent(sourceId)}`,
        { signal },
      ),
    )
    if (source.dataSourceId !== sourceId || !Array.isArray(source.recentSyncJobs))
      throw new Error('Invalid data source detail response')
    return source
  },
}
