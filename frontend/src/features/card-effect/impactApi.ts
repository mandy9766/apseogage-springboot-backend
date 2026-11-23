import { ApiError, apiFetch } from '@/shared/api'
import type { components } from '@/shared/api'

/**
 * CARD-09 저장 전 카드 영향 요약 어댑터.
 *
 * <p>계약은 `REVIEW` 이고 이 파일이 승인을 뜻하지 않는다. 292(AI-002)가 Gateway →
 * `SIM-I03` → `AI-I02`(`purpose=CARD_IMPACT_SUMMARY`) 경로를 구현했고 여기서는 **소비만** 한다.
 *
 * <p>요청 모양은 Gateway OpenAPI 에서 생성한 `CardImpactEffect` 를 정본으로 쓴다.
 * `card.md` 의 예시에는 `scope`·`changeCause`·`periodAnchor` 등이 더 있지만 생성 DTO 에는
 * 없다 — 서버가 실제로 읽는 것은 생성 쪽이다.
 *
 * <p>`null` 은 **호출 자체가 실패**한 것이다. 서버가 `UNAVAILABLE` 을 준 것과 구분하지만
 * 화면 처리는 같다 — 계약에 갈래가 하나뿐이라 없는 구분을 만들지 않는다. 어느 쪽이든
 * 입력과 저장·Simulation 경로는 그대로 남는다 (FR-AI-013).
 */

export type CardImpactEffect = components['schemas']['CardImpactEffect']

export interface ImpactContext {
  businessId: string
  storeId: string
}

export interface CardImpactInput {
  title: string
  effects: readonly CardImpactEffect[]
  scheduleMode: 'USER_SELECTED' | 'AUTO_PLACED'
  /** `YYYY-MM`. 확인하지 못했으면 빈 배열이고, 월을 지어내지 않는다. */
  executionMonths: readonly string[]
  allowedMonths: readonly string[]
}

export interface CardImpactResult {
  available: boolean
  /** 장애·타임아웃·입력과 어긋난 출력이면 `null` 이다 (계약 §4). */
  summary: string | null
  limitations: readonly string[]
}

export type CardSummarizer = (
  input: CardImpactInput & { signal: AbortSignal },
) => Promise<CardImpactResult | null>

/** 없는 동안 쓰는 어댑터 — 항상 호출 실패로 다룬다. 직접 입력 경로가 그대로 남는다. */
export const unavailableSummarizer: CardSummarizer = async () => null

export const createCard09Summarizer =
  ({ businessId, storeId }: ImpactContext): CardSummarizer =>
  async ({ title, effects, scheduleMode, executionMonths, allowedMonths, signal }) => {
    try {
      const res = await apiFetch<components['schemas']['CardImpactSummaryResponse']>(
        `/businesses/${businessId}/stores/${storeId}/card-impact-summary`,
        {
          method: 'POST',
          signal,
          body: JSON.stringify({
            title,
            effects,
            scheduleMode,
            executionMonths,
            allowedMonths,
          }),
        },
      )
      return {
        available: res.status === 'AVAILABLE',
        // 계약이 "입력과 불일치한 출력은 summary=null" 이라고 적었다. 빈 문자열도 문장이 아니다.
        summary: res.status === 'AVAILABLE' && res.summary ? res.summary : null,
        limitations: res.limitations ?? [],
      }
    } catch (error) {
      // 취소는 그대로 던진다 — 호출자가 늦은 응답 폐기와 구분한다.
      if (error instanceof DOMException && error.name === 'AbortError') throw error
      // fetch 는 연결 실패에 TypeError 로 거부한다. 서버가 안 떠 있어도 화면이 멈추지 않는다.
      if (error instanceof ApiError || error instanceof TypeError) return null
      throw error
    }
  }
