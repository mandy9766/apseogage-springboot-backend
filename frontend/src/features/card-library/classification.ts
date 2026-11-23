/**
 * 사용자 정의 카드 분류 — 요청 컨텍스트와 늦은 응답 폐기를 가진 순수 상태 기계.
 *
 * `IDLE → CLASSIFYING → SUGGESTED | UNAVAILABLE`, 제목이 바뀌면 `STALE`.
 * CARD-10 §4 가 "결과가 도착하기 전에 카드 입력이 바뀌면 요청 컨텍스트가 다른 응답을 폐기한다"
 * 고 요구한다 — `requestId` 가 그 컨텍스트다. AI 가 없어도 흐름은 멈추지 않는다 (FR-AI-013):
 * `UNAVAILABLE` 이면 로컬 규칙으로 초안을 만들고 사용자가 직접 고른다.
 */
import type { CardCategoryCode, EffectType } from '@/entities/scenario-card'
import type { CardClassification } from './model'

export type ClassificationStatus = 'IDLE' | 'CLASSIFYING' | 'SUGGESTED' | 'UNAVAILABLE' | 'STALE'

export interface ClassificationState {
  status: ClassificationStatus
  /** 이 상태가 가리키는 카드명. 요청 컨텍스트의 일부다. */
  title: string
  /** 진행 중이거나 마지막으로 끝난 요청. `0` 은 요청한 적 없음. */
  requestId: number
  /** 화면에 보여줄 제안. `STALE` 은 마지막 제안을 흐리게 유지한다. */
  suggestion: CardClassification | null
  source: 'AI' | 'LOCAL' | null
}

export const IDLE_CLASSIFICATION: ClassificationState = {
  status: 'IDLE',
  title: '',
  requestId: 0,
  suggestion: null,
  source: null,
}

/**
 * 로컬 규칙 — `SimPick` 의 `GUESS` 정규식을 옮겼다. 카테고리와 일회/반복만 추정하고
 * 예시 금액·효과 문구는 가져오지 않는다 (예시 금액을 확정값으로 채우지 않는다).
 * 프로토타입에서 매장·설비와 자금은 `월` 없는 일시금이었다.
 */
const LOCAL_RULES: readonly [RegExp, CardCategoryCode, EffectType][] = [
  [/채용|알바|직원|사람|급여|인건/, 'STAFF', 'RECURRING_EXPENSE'],
  [/기계|장비|머신|인테리어|공사|매장|이전|확장|리모델|수리/, 'FACILITY', 'ONE_TIME_EXPENSE'],
  [/광고|홍보|마케팅|배달|메뉴|가격|쿠폰|멤버십|SNS|이벤트/, 'MARKETING', 'RECURRING_EXPENSE'],
  [/대출|상환|이자|임대|보험|세금|자금/, 'FINANCE', 'ONE_TIME_EXPENSE'],
  [/원재료|재료|거래처|재고|구매|납품|공급/, 'OPERATION', 'RECURRING_EXPENSE'],
  [/상승|급감|지연|사고|돌발|위기/, 'EXTERNAL', 'RECURRING_EXPENSE'],
]

const LOCAL_LIMITATION = 'AI 분류를 받지 못해 카드 이름의 단어로 추정했어요. 직접 골라주세요.'

export function guessClassification(title: string): CardClassification {
  const hit = LOCAL_RULES.find(([pattern]) => pattern.test(title))
  return hit
    ? { category: hit[1], effectType: hit[2], limitations: [LOCAL_LIMITATION] }
    : { category: null, effectType: 'RECURRING_EXPENSE', limitations: [LOCAL_LIMITATION] }
}

/** 요청을 시작한다. `requestId` 는 호출자가 단조 증가로 발급한다. */
export const beginClassification = (
  state: ClassificationState,
  title: string,
  requestId: number,
): ClassificationState => ({ ...state, status: 'CLASSIFYING', title, requestId })

/**
 * 응답을 반영한다. 요청 컨텍스트가 다르면(다른 `requestId`, 이미 끝났거나 `STALE`) 버린다.
 * `null` 은 AI 실패/후보 없음 — 로컬 규칙으로 대신한다.
 */
export function resolveClassification(
  state: ClassificationState,
  requestId: number,
  result: CardClassification | null,
): ClassificationState {
  if (state.status !== 'CLASSIFYING' || state.requestId !== requestId) return state
  return result
    ? { ...state, status: 'SUGGESTED', suggestion: result, source: 'AI' }
    : {
        ...state,
        status: 'UNAVAILABLE',
        suggestion: guessClassification(state.title),
        source: 'LOCAL',
      }
}

/** 제목이 바뀌면 이전 제안은 `STALE` 이다. 진행 중이던 요청의 응답은 이제 버려진다. */
export function invalidateClassification(
  state: ClassificationState,
  title: string,
): ClassificationState {
  if (state.status === 'IDLE' || state.title === title) return state
  return { ...state, status: 'STALE', title }
}
