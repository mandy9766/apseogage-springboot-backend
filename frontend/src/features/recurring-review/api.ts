import { apiFetch } from '@/shared/api/client'
import { categories } from './model'
import type { CandidatePage, ReviewApi, Scope } from './model'

function path(scope: Scope) {
  return `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/recurring-candidates`
}
// Production never falls back to fixtures. Only a verified active scope may bind this adapter.
export const recurringReviewApi: ReviewApi = {
  list: async (scope, page, status, signal) => {
    const result = await apiFetch<CandidatePage>(
      `${path(scope)}?${new URLSearchParams({ page: String(page), size: '20', ...(status ? { status } : {}) })}`,
      { signal },
    )
    if (
      !result ||
      !Array.isArray(result.content) ||
      !result.page ||
      !Number.isSafeInteger(result.page.totalPages) ||
      result.page.totalPages < 0 ||
      result.content.some(
        (c) =>
          !c ||
          !categories.includes(c.suggestedCategory) ||
          (c.confirmedCategory != null && !categories.includes(c.confirmedCategory)) ||
          (c.classificationSource != null &&
            !['USER_INPUT', 'MERCHANT_RULE', 'AI_INTERPRETED'].includes(c.classificationSource)) ||
          (c.categoryConfidence != null &&
            (typeof c.categoryConfidence !== 'number' ||
              !Number.isFinite(c.categoryConfidence) ||
              c.categoryConfidence < 0 ||
              c.categoryConfidence > 1)) ||
          !Number.isSafeInteger(c.averageAmount) ||
          (c.confirmedAmount != null && !Number.isSafeInteger(c.confirmedAmount)) ||
          !Array.isArray(c.evidenceTransactions) ||
          c.evidenceTransactions.some((t) => !Number.isSafeInteger(t.amount)),
      )
    ) {
      throw new Error('후보 응답 형식을 확인할 수 없습니다.')
    }
    return result
  },
  decide: (scope, id, decision) =>
    apiFetch(`${path(scope)}/${encodeURIComponent(id)}`, {
      method: 'PATCH',
      body: JSON.stringify(decision),
      skipAuthRetry: true,
    }),
  bulk: (scope, ids, status, key) => {
    const unique = [...new Set(ids)]
    if (
      !unique.length ||
      unique.length > 100 ||
      unique.some((id) => !/^rp_[a-zA-Z0-9]{1,37}$/.test(id))
    )
      return Promise.reject(new Error('선택할 후보는 1~100건이어야 합니다.'))
    return apiFetch(`${path(scope)}/bulk-confirm`, {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      body: JSON.stringify({ candidateIds: unique, status }),
      skipAuthRetry: true,
    })
  },
}
