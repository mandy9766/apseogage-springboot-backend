/**
 * 카드 라이브러리(FE-012)의 FE 내부 모델. HTTP DTO 가 아니다.
 *
 * 화면(`pages/ui/simulation.tsx` 의 `SimPick`)이 갖고 있던 인라인 금액 편집과 사용자 정의 카드
 * 분류 로직을 정식 레이어로 옮긴 것이다. 화면은 이 slice 의 순수 함수를 호출만 한다.
 * 근거: docs/specs/2026-09-08-card-library-fe012.md §핵심 설계 2·4, §2026-09-10 설계 개정 ②.
 */
import type { CardCategoryCode, EffectType } from '@/entities/scenario-card'
import type { RecommendationResult } from './recommendation'

/**
 * 사용자 정의 카드의 분류 제안 — CARD-10 `suggestions`의 정성 효과와 로컬 카드명 규칙에서 온다.
 * **값(금액·비율·기간)은 절대 담지 않는다** (FR-SCN-014).
 */
export interface CardClassification {
  category: CardCategoryCode | null
  effectType: EffectType
  limitations: readonly string[]
}

/**
 * 분류 요청 어댑터. `null` 은 AI 실패·후보 없음(`UNAVAILABLE`) 이며 흐름을 막지 않는다 (FR-AI-013).
 * 취소는 `AbortError` 로 거부한다 — 호출자가 늦은 응답과 구분한다.
 */
export type CardClassifier = (input: {
  title: string
  signal: AbortSignal
}) => Promise<CardClassification | null>

/**
 * 추천 요청 어댑터 (CARD-10 `suggestions`).
 *
 * `null` 은 <b>호출 실패</b>다 — 근거 시점을 알 수 없어 기준 미확인으로 다룬다. 서버가
 * `UNAVAILABLE` 을 준 것과 다르다 (그때는 `basis` 가 있을 수 있다). 어느 쪽이든 흐름을
 * 막지 않는다 (FR-AI-013) — 사용자가 직접 카드를 고르고 값을 입력하는 경로가 남는다.
 *
 * 취소는 `AbortError` 로 거부한다 — 호출자가 늦은 응답과 구분한다.
 */
export type CardRecommender = (input: {
  /** 프리셋 카드면 그 ID. 직접 입력 카드면 `null`. */
  presetId?: string | null
  /** 직접 입력 카드의 제목. 프리셋이면 `null`. */
  customTitle?: string | null
  /** 확인된 직접 효과. 미입력이 기본이다 — CARD-10 은 입력 전 안내다. */
  directEffects: readonly { effectType: string; direction: string; rateBasis: string | null }[]
  signal: AbortSignal
}) => Promise<RecommendationResult | null>
