import { apiFetch, type components } from '@/shared/api'

/**
 * 사업장 API 호출 (BIZ-01·04).
 *
 * 타입은 Gateway OpenAPI 에서 생성된 `schema.d.ts` 를 그대로 쓴다. 손으로 DTO 를 만들면
 * contract job 이 잡아내는 드리프트를 여기서 다시 만든다 — `features/auth/api.ts` 와 같은 이유다.
 */
type Schemas = components['schemas']

export type BusinessCreateRequest = Schemas['BusinessCreateRequest']
export type BusinessResponse = Schemas['BusinessResponse']
export type BusinessSummary = Schemas['BusinessSummary']
export type BusinessPageResponse = Schemas['BusinessPageResponse']

/** 계약이 정한 업종 5종. 화면 선택지는 이 목록 밖으로 나가지 않는다. */
export type Industry = BusinessCreateRequest['industry']

export const INDUSTRY_LABELS: ReadonlyArray<{ value: Industry; label: string }> = [
  { value: 'CAFE', label: '카페' },
  { value: 'RESTAURANT', label: '음식점' },
  { value: 'BAKERY', label: '베이커리' },
  { value: 'BAR', label: '주점' },
  { value: 'OTHER', label: '그 외' },
]

export const businessApi = {
  /** BIZ-04. 사업장이 없으면 빈 `content` 다 — 그 상태가 온보딩의 시작점이다. */
  list: (page = 0, signal?: AbortSignal) =>
    apiFetch<BusinessPageResponse>(page === 0 ? '/businesses' : `/businesses?page=${page}&size=20`, { signal }),

  /** The picker and store consumers need every accessible business, not just the first 20. */
  listAll: async (signal?: AbortSignal): Promise<{ content: BusinessSummary[] }> => {
    let page = await businessApi.list(0, signal)
    const content = [...page.content]
    while (page.page?.hasNext) {
      signal?.throwIfAborted()
      page = await businessApi.list(page.page.number + 1, signal)
      content.push(...page.content)
    }
    return { content }
  },

  /**
   * BIZ-02. 목록(`BusinessSummary`)에는 업종·최소 유지 잔액이 없다 — 그 값이 필요하면
   * 선택한 사업장 하나를 여기서 읽는다.
   */
  get: (businessId: string) => apiFetch<BusinessResponse>(`/businesses/${businessId}`),

  /**
   * BIZ-01. 같은 시도의 재전송은 같은 키여야 사업장이 둘 생기지 않는다 —
   * 키 수명은 호출자가 관리한다.
   */
  create: (body: BusinessCreateRequest, idempotencyKey: string) =>
    apiFetch<BusinessResponse>('/businesses', {
      method: 'POST',
      body: JSON.stringify(body),
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
}
