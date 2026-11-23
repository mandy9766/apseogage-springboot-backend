/** CARD-10 어댑터. 직접 카드 분류는 승인된 `suggestions`를 우선하고 이전 응답의 `classification`도 호환한다. */
import type { CardCategoryCode, EffectDirection, EffectType } from '@/entities/scenario-card'
import { ApiError, apiFetch } from '@/shared/api'
import type { CardClassification, CardClassifier, CardRecommender } from './model'
import { guessClassification } from './classification'
import type { SourceRefType } from './recommendation'

/** CARD-10 응답 중 이 어댑터가 읽는 부분. 전체 DTO 가 아니다. */
interface Card10Response {
  status: 'AVAILABLE' | 'UNAVAILABLE'
  classification?: {
    suggestedCategory: CardCategoryCode
    suggestedEffectType: EffectType
    limitations?: string[]
  } | null
  suggestions?: { effectType: EffectType; limitations?: string[] }[]
}

/**
 * CARD-10 응답 중 추천 경로가 읽는 부분.
 *
 * <p>위 {@link Card10Response} 와 같은 엔드포인트지만 읽는 필드가 다르다 — 저쪽은
 * `classification`은 이전 호환 필드고, 현재 서버 계약은 `suggestions`다.
 *
 * <p>`context` 는 <b>확인된 근거가 있을 때만</b> 온다. 없으면 매장 기준 자체를 확인하지
 * 못한 것이라 요청의 `twinVersion` 으로 대신 채우면 안 된다.
 */
interface Card10Recommendations {
  status: 'AVAILABLE' | 'UNAVAILABLE'
  context?: { twinVersion: number; dataAsOf: string } | null
  suggestions?: {
    suggestionId: string
    title: string
    reason: string
    effectType: EffectType
    direction: EffectDirection
    rateBasis?: string | null
    sourceRefs?: { type: SourceRefType; referenceId?: string | null; label?: string | null; asOf?: string | null }[]
    limitations?: string[]
  }[]
  limitations?: string[]
}

export interface ClassifierContext {
  businessId: string
  storeId: string
  /** 매장 소유 Twin Snapshot 버전. 응답 근거 시점이다. */
  twinVersion: number
}

/** 없는 동안 쓰는 어댑터 — 항상 `UNAVAILABLE`. 로컬 규칙 경로를 그대로 탄다. */
export const unavailableClassifier: CardClassifier = async () => null

export const createCard10Classifier =
  ({ businessId, storeId, twinVersion }: ClassifierContext): CardClassifier =>
  async ({ title, signal }): Promise<CardClassification | null> => {
    try {
      const res = await apiFetch<Card10Response>(
        `/businesses/${businessId}/stores/${storeId}/card-effect-recommendations`,
        {
          method: 'POST',
          signal,
          body: JSON.stringify({
            presetId: null,
            customTitle: title,
            directEffects: [],
            twinVersion,
            useExternalContext: false,
          }),
        },
      )
      if (res.status !== 'AVAILABLE') return null
      const c = res.classification
      if (!c) {
        const first = res.suggestions?.[0]
        if (!first) return null
        const local = guessClassification(title)
        const effectType = first.effectType
        return {
          category: local.category,
          effectType:
            effectType === 'ONE_TIME_EXPENSE' ||
            effectType === 'RECURRING_EXPENSE' ||
            effectType === 'ONE_TIME_INCOME' ||
            effectType === 'RECURRING_INCOME'
              ? effectType
              : local.effectType,
          limitations: first.limitations ?? [],
        }
      }
      return {
        category: c.suggestedCategory,
        effectType: c.suggestedEffectType,
        limitations: c.limitations ?? [],
      }
    } catch (error) {
      // 취소는 그대로 던진다 — 늦은 응답 폐기와 구분한다. 그 밖의 API 오류는 UNAVAILABLE 이다.
      // 연결 실패의 TypeError 도 포함한다 — 주석이 밝힌 의도가 구현에 빠져 있었다.
      if (error instanceof DOMException && error.name === 'AbortError') throw error
      if (error instanceof ApiError || error instanceof TypeError) return null
      throw error
    }
  }

/**
 * 추천 요청 어댑터.
 *
 * <p>`null` 은 <b>호출 자체가 실패</b>한 것이다 — 근거 시점을 알 수 없으므로 호출자가
 * 기준 미확인으로 다룬다. 서버가 `UNAVAILABLE` 을 준 것과 구분된다: 그때는 `context` 가
 * 있을 수 있고, 그러면 "매장 기준은 확인됐고 AI 만 실패" 라는 뜻이다.
 *
 * <p>취소는 `AbortError` 로 그대로 던진다 — 호출자가 늦은 응답 폐기와 구분한다.
 */
export const createCard10Recommender =
  ({ businessId, storeId, twinVersion }: ClassifierContext): CardRecommender =>
  async ({ presetId, customTitle, directEffects, signal }) => {
    try {
      const res = await apiFetch<Card10Recommendations>(
        `/businesses/${businessId}/stores/${storeId}/card-effect-recommendations`,
        {
          method: 'POST',
          signal,
          body: JSON.stringify({
            presetId: presetId ?? null,
            customTitle: customTitle ?? null,
            directEffects,
            twinVersion,
            useExternalContext: false,
          }),
        },
      )
      return {
        available: res.status === 'AVAILABLE',
        basis: res.context ?? null,
        suggestions: (res.suggestions ?? []).map((s) => ({
          suggestionId: s.suggestionId,
          title: s.title,
          reason: s.reason,
          effectType: s.effectType,
          direction: s.direction,
          rateBasis: s.rateBasis ?? null,
          // 출처를 버리면 화면이 매장 근거와 일반 가설을 구분할 수 없다 (BR-042).
          sourceRefs: (s.sourceRefs ?? []).map((ref) => ({
            type: ref.type,
            referenceId: ref.referenceId ?? null,
            label: ref.label ?? null,
            asOf: ref.asOf ?? null,
          })),
          limitations: s.limitations ?? [],
        })),
        limitations: res.limitations ?? [],
      }
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') throw error
      // fetch 는 연결 실패에 TypeError 로 거부한다 (WHATWG fetch). ApiError 만 잡으면
      // 서버가 안 뜬 상태에서 그대로 전파돼 "호출 실패 → 기준 미확인" 이 작동하지 않는다.
      // 그 밖의 예외는 우리 쪽 결함이므로 삼키지 않고 던진다.
      if (error instanceof ApiError || error instanceof TypeError) return null
      throw error
    }
  }

/** 없는 동안 쓰는 어댑터 — 항상 호출 실패로 다룬다. 직접 입력 경로가 그대로 남는다. */
export const unavailableRecommender: CardRecommender = async () => null
