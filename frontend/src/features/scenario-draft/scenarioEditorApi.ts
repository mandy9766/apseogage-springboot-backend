import { z } from 'zod'
import { apiFetch, apiFetchResponse } from '@/shared/api'
import type { DraftScope } from './scenarioDraftStore'

export interface EditorEffect {
  effectId?: string | null
  effectRole: string
  effectType: string
  enabled: boolean
  inputMode: string
  value: number | null
  valueUnit: string
  direction: string
  confirmedByUser: boolean
  [key: string]: unknown
}
export interface EditorCard {
  cardId: string
  presetId?: string | null
  kind: string
  actionType: string
  title: string
  status: string
  locked: boolean
  effects: EditorEffect[]
  scheduleMode: string
  executionMonths: string[]
  allowedMonths: string[]
  runDurationMonths: number | null
  missingFields: string[]
}
export interface OperatingPolicy {
  profileType: 'KEEP_RESERVE' | 'MAX_REVENUE'
  reserveRatio: number | null
  basis: string
  targetMetric: string
  policyVersion: string
}
const cardSchema = z
  .object({
    cardId: z.string().min(1),
    presetId: z.string().nullish(),
    kind: z.string(),
    actionType: z.string(),
    title: z.string(),
    status: z.string(),
    locked: z.boolean(),
    effects: z.array(
      z
        .object({
          effectRole: z.string(),
          effectType: z.string(),
          enabled: z.boolean(),
          inputMode: z.string(),
          value: z
            .number()
            .nullish()
            .transform((value) => value ?? null),
          valueUnit: z.string(),
          direction: z.string(),
          confirmedByUser: z.boolean(),
        })
        .passthrough(),
    ),
    scheduleMode: z.string(),
    executionMonths: z.array(z.string()),
    allowedMonths: z.array(z.string()),
    runDurationMonths: z
      .number()
      .int()
      .nullish()
      .transform((value) => value ?? null),
    missingFields: z.array(z.string()).default([]),
  })
  .passthrough()
const detailSchema = z
  .object({
    scenarioId: z.string().min(1),
    name: z.string().min(1),
    status: z.literal('DRAFT'),
    scenarioVersion: z.number().int().positive(),
    twinVersion: z.number().int().positive(),
    horizonMonths: z.literal(12),
    evaluation: z
      .object({
        saved: z.null(),
        latest: z.null(),
        stale: z.literal(false),
        lastReevaluatedAt: z.null(),
      })
      .optional(),
    cards: z.array(cardSchema),
    operatingPolicy: z
      .object({
        profileType: z.enum(['KEEP_RESERVE', 'MAX_REVENUE']),
        reserveRatio: z
          .number()
          .nullish()
          .transform((value) => value ?? null),
        basis: z.string(),
        targetMetric: z.string(),
        policyVersion: z.string(),
      })
      .nullable(),
  })
  .passthrough()
export interface EditorScenario {
  scenarioId: string
  name: string
  status: 'DRAFT'
  scenarioVersion: number
  twinVersion: number
  horizonMonths: 12
  operatingPolicy: OperatingPolicy | null
  cards: EditorCard[]
  etag: string
  evaluation?: { saved: null; latest: null; stale: false; lastReevaluatedAt: null }
}
const base = (s: DraftScope) =>
  `/businesses/${encodeURIComponent(s.businessId)}/stores/${encodeURIComponent(s.storeId)}/scenarios`
function etag(headers: Headers) {
  const value = headers.get('ETag')
  if (!value) throw new Error('Missing scenario ETag')
  return value
}
export const scenarioEditorApi = {
  resume: async (scope: DraftScope, signal: AbortSignal): Promise<EditorScenario | null> => {
    const page = z
      .object({
        content: z.array(z.object({ scenarioId: z.string() })),
        page: z.object({ totalElements: z.number().int(), totalPages: z.number().int() }),
      })
      .parse(await apiFetch<unknown>(`${base(scope)}?status=DRAFT&page=0&size=20`, { signal }))
    if (page.page.totalElements > 1 || page.content.length > 1)
      throw new Error('Multiple drafts in one scope')
    if (page.page.totalElements !== page.content.length) throw new Error('Incomplete draft list')
    return page.content[0]
      ? scenarioEditorApi.detail(scope, page.content[0].scenarioId, signal)
      : null
  },
  detail: async (
    scope: DraftScope,
    scenarioId: string,
    signal: AbortSignal,
  ): Promise<EditorScenario> => {
    const reply = await apiFetchResponse<unknown>(
      `${base(scope)}/${encodeURIComponent(scenarioId)}`,
      { signal },
    )
    const body = detailSchema.parse(reply.data)
    if (body.scenarioId !== scenarioId) throw new Error('Wrong scenario detail')
    return { ...body, cards: body.cards as EditorCard[], etag: etag(reply.headers) }
  },
  create: async (
    scope: DraftScope,
    body: { name: string; baseTwinVersion: number },
    key: string,
    signal: AbortSignal,
  ) => {
    const reply = await apiFetchResponse<{ scenarioId: string }>(base(scope), {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      body: JSON.stringify({ ...body, horizonMonths: 12 }),
      signal,
    })
    if (!reply.data.scenarioId) throw new Error('Missing created scenario')
    return reply.data.scenarioId
  },
  discard: (scope: DraftScope, scenarioId: string, signal: AbortSignal, ifMatch?: string) =>
    apiFetch<void>(`${base(scope)}/${encodeURIComponent(scenarioId)}`, {
      method: 'DELETE',
      ...(ifMatch ? { headers: { 'If-Match': ifMatch } } : {}),
      signal,
    }),
  addCard: (
    scope: DraftScope,
    scenarioId: string,
    match: string,
    body: unknown,
    key: string,
    signal: AbortSignal,
  ) =>
    apiFetchResponse<unknown>(`${base(scope)}/${encodeURIComponent(scenarioId)}/cards`, {
      method: 'POST',
      headers: { 'If-Match': match, 'Idempotency-Key': key },
      body: JSON.stringify(body),
      signal,
    }),
  patchCard: (
    scope: DraftScope,
    scenarioId: string,
    cardId: string,
    match: string,
    body: unknown,
    signal: AbortSignal,
  ) =>
    apiFetchResponse<unknown>(
      `${base(scope)}/${encodeURIComponent(scenarioId)}/cards/${encodeURIComponent(cardId)}`,
      { method: 'PATCH', headers: { 'If-Match': match }, body: JSON.stringify(body), signal },
    ),
  timeline: (scope: DraftScope, scenarioId: string, body: unknown, signal: AbortSignal) =>
    apiFetch<unknown>(`${base(scope)}/${encodeURIComponent(scenarioId)}/timeline`, {
      method: 'PATCH',
      body: JSON.stringify(body),
      signal,
    }),
  preview: (scope: DraftScope, scenarioId: string, body: unknown, signal: AbortSignal) =>
    apiFetch<unknown>(`${base(scope)}/${encodeURIComponent(scenarioId)}/preview`, {
      method: 'POST',
      body: JSON.stringify(body),
      signal,
    }),
}
