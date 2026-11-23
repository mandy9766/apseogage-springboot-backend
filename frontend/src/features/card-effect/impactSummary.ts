import { WON_PER_MAN } from '@/shared/lib/money'
import type { CardSchedule } from '@/features/scenario-draft/cardDraft'
import {
  executionSchedule,
  executionStartIndexes,
  scheduleDuration,
  type ScheduleMode,
  type ScheduleState,
} from '@/features/scenario-draft/executionSchedule'
import { RIPPLE_SIDES, confirmRippleSide, type RippleCardInput } from './effectForm'
import type { CardImpactEffect, CardImpactResult } from './impactApi'

/**
 * CARD-09 요약의 **입력 조립**과 **상태 전이**.
 *
 * <h2>확정 입력만 싣는다</h2>
 * `BR-035` 가 "AI 종합 영향 요약은 확정 입력을 설명한다" 고 정했고 `FR-AI-004` 가 요약에
 * 새 효과를 섞지 말라고 한다. 그래서 payload 는 MR 3 의 검증기(`confirmRippleSide`)를
 * 통과한 효과만 담는다 — 미입력·꺼짐·기간 누락은 애초에 실리지 않는다.
 *
 * <p>확정 효과가 하나도 없으면 **호출하지 않는다.** 설명할 입력이 없는데 부르면 모델이
 * 없는 내용을 지어낼 자리를 준다.
 *
 * <h2>비율은 분수로 보낸다</h2>
 * `confirmRippleSide` 가 `10%` 를 `0.1` 로 바꾼다. 화면 표기(%)를 그대로 보내면 서버가
 * 열 배로 읽는다. 단위 환산은 검증기 한 곳에서만 한다.
 */

export type ImpactStatus = 'IDLE' | 'REQUESTING' | 'AVAILABLE' | 'UNAVAILABLE' | 'STALE'

/**
 * 요청 컨텍스트. 카드·확정 효과·실행 월 셋이다.
 *
 * 셋 중 하나라도 바뀌면 앞서 받은 문장은 다른 입력을 설명하는 것이 된다 (FR-SCN-016).
 */
export interface ImpactKey {
  card: string
  effects: readonly string[]
  months: readonly string[]
  /**
   * 일정 모드. 같은 카드·효과·월이라도 모드가 다르면 서버가 다른 것을 설명한다 —
   * `USER_SELECTED` 는 확정 실행 월을, `AUTO_PLACED` 는 허용 월을 근거로 삼는다.
   * 빠뜨리면 모드만 바꿨을 때 이전 문장이 확정 결과처럼 남는다 (FR-SCN-016).
   */
  scheduleMode: string
}

export interface ImpactState {
  status: ImpactStatus
  key: ImpactKey | null
  /** 진행 중이거나 마지막으로 끝난 요청. `0` 은 요청한 적 없음. */
  requestId: number
  /** 확정 입력을 설명한 문장. 장애·불일치면 `null` 이다. */
  summary: string | null
  limitations: readonly string[]
}

export const IDLE_IMPACT: ImpactState = {
  status: 'IDLE',
  key: null,
  requestId: 0,
  summary: null,
  limitations: [],
}

/**
 * 카드의 직접 효과.
 *
 * <p><b>확정 기록이 근거다.</b> 화면의 금액 맵은 프리셋 예시값(`SIM_MONEY`)으로 채워져 있어
 * "값이 있다" 가 "사장님이 정했다" 를 뜻하지 않는다 — `simulation.tsx` 가 "예시 금액은 확정
 * 효과가 아니다" 라고 적고, 사용자가 직접 편집을 확정했을 때만 `confirmed` 를 남긴다.
 * 그 기록이 없으면 직접 효과를 싣지 않는다 (BR-035 · FR-AI-004).
 */
export interface DirectImpactInput {
  /** 사용자가 편집을 확정했을 때만 있는 기록. 없으면 싣지 않는다. */
  confirmed: { effectType: string; direction: string } | null
  /** 화면이 들고 있는 **부호 있는 만원** 값. 계약은 원 단위 양수라 여기서 환산한다. */
  manWon: number | null
  recurrence: string
  durationMonths: number
}

/**
 * CARD-09 에 보낼 효과 목록을 만든다.
 *
 * @returns 확정된 것만. 하나도 없으면 빈 배열이고, 호출자는 그때 요청하지 않는다
 */
export function impactEffects(
  card: string,
  cfg: RippleCardInput | null | undefined,
  direct?: DirectImpactInput | null,
): CardImpactEffect[] {
  const out: CardImpactEffect[] = []

  if (direct?.confirmed && typeof direct.manWon === 'number' && Number.isFinite(direct.manWon)) {
    out.push({
      effectRole: 'DIRECT',
      effectType: direct.confirmed.effectType,
      enabled: true,
      inputMode: 'DIRECT',
      /* 만원 → 원 정수. 부호는 direction 이 지므로 숫자는 양수다 (card-effect.md §direction).
         만원 입력은 소수 4자리를 허용하므로(`parseManWonInput`) 3원이 `0.0003만원` 으로 남고
         되곱하면 `2.9999…` 가 된다. `cardDraft.ts` 와 같이 마지막에 한 번 반올림한다. */
      value: Math.round(Math.abs(direct.manWon) * WON_PER_MAN),
      valueUnit: 'KRW',
      direction: direct.confirmed.direction,
      valueOperation: 'DELTA',
      recurrence: direct.recurrence,
      // 직접 효과는 실행 월에 발생한다 — 기준 실행 월이 0 이다.
      startOffsetMonths: 0,
      durationMonths: direct.durationMonths,
    })
  }

  // 꺼진 카드의 나비효과는 계산에서 빠지므로 요약에도 넣지 않는다 (FR-SCN-020).
  if (cfg?.on) {
    for (const side of RIPPLE_SIDES) {
      // 0 으로 확정한 효과는 적용할 것이 없어 설명할 입력이 아니다.
      if (!cfg[side]?.has || cfg[side].pct === 0) continue
      /* 프리셋이 채워 둔 값은 확정 입력이 아니다. `ripConfig` 가 on:true 와 비율을 자동으로
         넣으므로 사장님이 직접 만진 쪽만 싣는다 (BR-035 · FR-AI-004). 카드 단위 `on` 은
         자동으로 켜져 있어 확정의 근거가 되지 못한다. */
      if (!cfg[side].confirmed) continue
      const { draft } = confirmRippleSide(card, cfg, side)
      if (!draft) continue
      out.push({
        effectRole: 'BUTTERFLY',
        effectType: side === 'up' ? 'REVENUE_RATE_CHANGE' : 'EXPENSE_RATE_CHANGE',
        enabled: true,
        inputMode: 'DIRECT',
        value: draft.value,
        valueUnit: draft.valueUnit,
        direction: draft.direction,
        valueOperation: 'DELTA',
        rateBasis: draft.rateBasis ?? undefined,
        recurrence: 'NONE',
        startOffsetMonths: draft.startOffsetMonths,
        durationMonths: draft.durationMonths,
      })
    }
  }

  return out
}

export interface ImpactRequestInput {
  card: string
  ripple: RippleCardInput | null | undefined
  /**
   * `simRuns` 결과. 배치 화면은 **첫 회차 하나만** 그리므로 여기엔 보통 한 쌍만 온다 —
   * 회차 집합은 `schedule` 이 진다.
   */
  runs: readonly (readonly number[])[]
  /** `SimWhen` 이 정한 회차 (`plans[card]`). 없으면 `runs` 가 말하는 대로 둔다. */
  schedule?: CardSchedule | null
  /** 기본 예상 12개월의 `YYYY-MM`. 확인하지 못했으면 빈 배열이다. */
  basisMonths: readonly string[]
  confirmed: DirectImpactInput['confirmed']
  manWon: number | null
  recurrence: string
  /** `알아서 정해주세요` 를 고른 카드. 실행 월이 확정 월이 아니다 (`FR-SCN-030`). */
  autoPlaced?: boolean
}

/**
 * CARD-09 요청의 `effects` 와 실행 월·일정 모드를 만든다.
 *
 * <p><b>`executionMonths` 는 회차 시작 월 집합이다</b> (`prototype-v6.md` §81). 실행 기간
 * 전체를 넣으면 10~12월 한 회차가 세 회차로 읽힌다. 지속 기간은 효과의 `durationMonths` 가 진다.
 *
 * <p>그 규칙은 여기서 다시 쓰지 않고 `executionSchedule` 모듈에 있다. 배치 화면의 `simRuns` 는
 * 첫 회차만 돌려주므로 **회차 집합과 길이 모두** `schedule`(`SimWhen` 의 `plans[card]`)에서 읽고
 * 배치 이동량만 반영한다 — 그러지 않으면 비연속 실행 월이 한 달로 줄어든다 (`BR-047` · `FR-SCN-019`).
 *
 * <p>고른 회차를 그대로 옮길 수 없으면 `scheduleState` 가 `READY` 가 아니다. 호출자는 그때
 * **부르지 않는다** — 일부 회차만 보내면 사장님이 만들지 않은 계획을 설명하게 된다.
 */
export function impactRequest({
  card,
  ripple,
  runs,
  schedule: cardSchedule,
  basisMonths,
  confirmed,
  manWon,
  recurrence,
  autoPlaced = false,
}: ImpactRequestInput): {
  effects: CardImpactEffect[]
  months: string[]
  scheduleMode: ScheduleMode
  runDurationMonths: number
  scheduleState: ScheduleState
} {
  const schedule = executionSchedule({
    startIndexes: executionStartIndexes(cardSchedule, runs),
    runDurationMonths: scheduleDuration(cardSchedule, runs),
    basisMonths,
    autoPlaced,
  })
  const effects = impactEffects(card, ripple, {
    confirmed,
    manWon,
    recurrence,
    durationMonths: schedule.runDurationMonths,
  })
  return {
    effects,
    months: schedule.executionMonths,
    scheduleMode: schedule.scheduleMode,
    runDurationMonths: schedule.runDurationMonths,
    scheduleState: schedule.scheduleState,
  }
}

/** 효과 목록을 키로 압축한다. 값·기간·기준이 바뀌면 다른 키다. */
export const impactKey = (
  card: string,
  effects: readonly CardImpactEffect[],
  months: readonly string[],
  scheduleMode = 'USER_SELECTED',
): ImpactKey => ({
  card,
  effects: effects.map((e) => JSON.stringify(e)),
  months: [...months],
  scheduleMode,
})

export const sameImpactKey = (a: ImpactKey | null, b: ImpactKey | null): boolean => {
  if (a === null || b === null) return a === b
  return (
    a.card === b.card &&
    a.scheduleMode === b.scheduleMode &&
    a.effects.length === b.effects.length &&
    a.effects.every((e, i) => e === b.effects[i]) &&
    a.months.length === b.months.length &&
    a.months.every((m, i) => m === b.months[i])
  )
}

export const beginImpact = (state: ImpactState, key: ImpactKey, requestId: number): ImpactState => ({
  ...state,
  status: 'REQUESTING',
  key,
  requestId,
})

/**
 * 응답을 반영한다. 다른 `requestId` 의 응답은 버린다 — 입력을 고치고 다시 누르면
 * 먼저 보낸 요청이 나중에 도착할 수 있다.
 *
 * <p>호출 실패(`null`)와 서버의 `UNAVAILABLE` 을 같게 다룬다. 계약에 갈래가 하나뿐이라
 * 없는 구분을 만들지 않는다. 어느 쪽이든 입력·저장 경로는 살아 있다 (FR-AI-013).
 */
export function resolveImpact(
  state: ImpactState,
  requestId: number,
  result: CardImpactResult | null,
): ImpactState {
  if (state.status !== 'REQUESTING' || state.requestId !== requestId) return state

  if (!result || !result.available || !result.summary) {
    return {
      ...state,
      status: 'UNAVAILABLE',
      summary: null,
      limitations: result?.limitations ?? [],
    }
  }

  return {
    ...state,
    status: 'AVAILABLE',
    summary: result.summary,
    limitations: result.limitations,
  }
}

/**
 * 입력이 바뀌면 앞선 요약은 `STALE` 이다 (FR-SCN-016).
 *
 * <p>문장을 지우지 않고 남긴다 — 비율을 한 칸 고친 순간 화면이 비면 무엇을 읽고 있었는지
 * 잃는다. 대신 이전 입력의 설명이라는 것을 화면이 표시한다.
 */
export function invalidateImpact(state: ImpactState, key: ImpactKey): ImpactState {
  if (state.status === 'IDLE' || sameImpactKey(state.key, key)) return state
  return { ...state, status: 'STALE', key }
}
