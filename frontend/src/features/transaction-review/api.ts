import { z } from 'zod'
import { apiFetch } from '@/shared/api/client'
import { transactionCategories } from './model'
import type {
  ClassificationRule,
  ClassificationScope,
  ListFilters,
  RevertResult,
  RulePage,
  Scope,
  TransactionPage,
  Transaction,
  UpdateInput,
  UpdateResult,
} from './model'

const category = z.enum(transactionCategories)
const proposalResponse = z.object({
  transactionId: z.string(),
  category,
  confidence: z.number().min(0).max(1),
  source: z.enum(['MERCHANT_RULE', 'AI_INTERPRETED', 'UNCLASSIFIED', 'USER_INPUT']),
  reason: z.string().min(1).max(500),
  needsConfirmation: z.literal(true),
})
export type ClassificationProposal = z.infer<typeof proposalResponse>
const page = z.object({
  number: z.number().int(),
  size: z.number().int(),
  totalElements: z.number().int(),
  totalPages: z.number().int(),
  hasNext: z.boolean(),
})
const rulePageInfo = z.object({
  number: z.number().int(),
  size: z.number().int(),
  totalElements: z.number().int(),
  totalPages: z.number().int(),
  hasNext: z.boolean().optional(),
})
const transactionPage = z.object({
  content: z.array(
    z.object({
      eventId: z.string(),
      eventType: z.string(),
      direction: z.enum(['IN', 'OUT']),
      amount: z.number().int(),
      status: z.string(),
      occurredAt: z.string().nullable(),
      expectedAt: z.string().nullable(),
      category,
      counterparty: z.string().nullable(),
      memo: z.string().nullable(),
      // 게이트웨이가 존재를 강제하므로 클라이언트까지 필수로 둘 이유가 없다.
      // 롤링 배포 중 옛 응답이 오면 목록 전체가 파싱 실패로 죽는다.
      description: z.string().nullable().optional(),
      sourceType: z.string(),
      sourceId: z.string().nullable(),
      recurringPatternId: z.string().nullable(),
      confidence: z.number().nullable(),
      classificationSource: z.string(),
      needsReview: z.boolean(),
      excluded: z.boolean(),
      twinVersion: z.number().int().nullable(),
      oneTime: z.boolean(),
    }),
  ),
  page,
  summary: z.object({
    totalIn: z.number().int(),
    totalOut: z.number().int(),
    unclassifiedCount: z.number().int(),
  }),
})
const scopeResponse = z.object({
  appliedScope: z.enum(['THIS_ONLY', 'SAME_MERCHANT']),
  matchCondition: z.object({
    counterparty: z.string().nullable(),
    direction: z.enum(['IN', 'OUT']),
    storeId: z.string(),
    periodFrom: z.string().nullable(),
    periodTo: z.string().nullable(),
  }),
  affectedTransactionCount: z.number().int(),
  sample: z.array(
    z.object({
      transactionId: z.string(),
      occurredAt: z.string().nullable(),
      amount: z.number().int(),
      category: category.nullable(),
    }),
  ),
  scopeToken: z.string(),
})
const updateResponse = z.object({
  transactionId: z.string(),
  category: category.nullable(),
  classificationSource: z.literal('USER_INPUT'),
  excluded: z.boolean(),
  appliedScope: z.enum(['THIS_ONLY', 'SAME_MERCHANT']),
  affectedTransactionCount: z.number().int(),
  createdRule: z
    .object({
      ruleId: z.string(),
      counterpartyPattern: z.string().nullable(),
      revertible: z.boolean(),
    })
    .nullable(),
  memo: z.string().nullable(),
  twinRebuildRequired: z.boolean(),
  oneTime: z.boolean(),
})
const rulePage = z.object({
  content: z.array(
    z.object({
      ruleId: z.string(),
      counterpartyPattern: z.string().nullable(),
      category: category.nullable(),
      excluded: z.boolean(),
      excludeReason: z.string().nullable(),
      appliedCount: z.number().int(),
      createdBy: z.string(),
      createdAt: z.string(),
      revertible: z.boolean(),
    }),
  ),
  page: rulePageInfo,
})
const revertResponse = z.object({
  ruleId: z.string(),
  revertedCount: z.number().int(),
  skippedCount: z.number().int(),
  twinRebuildRequired: z.boolean(),
})
const base = (scope: Scope) =>
  `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}`

function listPath(scope: Scope, filters: ListFilters) {
  const q = new URLSearchParams()
  for (const [key, value] of Object.entries(filters))
    if (value !== undefined && value !== '')
      q.set(key, Array.isArray(value) ? value.join(',') : String(value))
  return `${base(scope)}/transactions?${q}`
}
export const transactionReviewApi = {
  async list(scope: Scope, filters: ListFilters, signal?: AbortSignal): Promise<TransactionPage> {
    return transactionPage.parse(await apiFetch(listPath(scope, filters), { signal }))
  },
  async exact(scope: Scope, eventId: string, signal?: AbortSignal): Promise<Transaction> {
    const result = transactionPage.parse(
      await apiFetch(listPath(scope, { eventId, excluded: true, page: 0, size: 1 }), { signal }),
    )
    if (
      result.content.length !== 1 ||
      result.content[0]?.eventId !== eventId ||
      result.page.number !== 0 ||
      result.page.size !== 1 ||
      result.page.totalElements !== 1 ||
      result.page.totalPages !== 1 ||
      result.page.hasNext
    )
      throw new Error('근거 거래를 정확히 확인할 수 없습니다. 목록을 새로고침해 주세요.')
    return result.content[0]
  },
  async scope(scope: Scope, eventId: string, signal?: AbortSignal): Promise<ClassificationScope> {
    return scopeResponse.parse(
      await apiFetch(
        `${base(scope)}/transactions/${encodeURIComponent(eventId)}/classification-scope?applyScope=SAME_MERCHANT`,
        { signal },
      ),
    )
  },
  async suggest(scope: Scope, eventId: string): Promise<ClassificationProposal> {
    const result = proposalResponse.parse(
      await apiFetch(
        `${base(scope)}/transactions/${encodeURIComponent(eventId)}/classification-suggestion`,
        { method: 'POST', skipAuthRetry: true },
      ),
    )
    if (result.transactionId !== eventId)
      throw new Error('선택한 거래의 제안이 아닙니다. 다시 확인해 주세요.')
    return result
  },
  async update(scope: Scope, eventId: string, input: UpdateInput): Promise<UpdateResult> {
    return updateResponse.parse(
      await apiFetch(`${base(scope)}/transactions/${encodeURIComponent(eventId)}`, {
        method: 'PATCH',
        body: JSON.stringify(input),
        skipAuthRetry: true,
      }),
    )
  },
  async rules(scope: Scope, pageNumber = 0, signal?: AbortSignal): Promise<RulePage> {
    return rulePage.parse(
      await apiFetch(`${base(scope)}/classification-rules?page=${pageNumber}&size=20`, { signal }),
    )
  },
  async revert(
    scope: Scope,
    rule: Pick<ClassificationRule, 'ruleId' | 'revertible'>,
  ): Promise<RevertResult> {
    if (!rule.revertible) throw new Error('이 규칙은 되돌릴 수 없습니다.')
    return revertResponse.parse(
      await apiFetch(`${base(scope)}/classification-rules/${encodeURIComponent(rule.ruleId)}`, {
        method: 'DELETE',
        skipAuthRetry: true,
      }),
    )
  },
}
