import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { ScheduleState } from '@/features/scenario-draft/executionSchedule'
import {
  createCard09Summarizer,
  unavailableSummarizer,
  type CardImpactEffect,
  type CardSummarizer,
  type ImpactContext,
} from './impactApi'
import {
  IDLE_IMPACT,
  beginImpact,
  impactKey,
  invalidateImpact,
  resolveImpact,
  type ImpactState,
} from './impactSummary'

/**
 * CARD-09 요약 요청의 **구동부**. 상태 전이는 `impactSummary.ts` 가, 호출은 `impactApi.ts` 가 한다.
 *
 * <h2>왜 자동으로 부르지 않는가</h2>
 * 비율을 한 칸 고칠 때마다 AI 를 부르면 요청이 쏟아진다. CARD-10 칩은 카드를 열 때 한 번이지만
 * 요약은 **입력이 끝난 뒤** 사장님이 누를 때 부른다. 대신 입력이 바뀌면 `STALE` 로 내려
 * 화면의 문장이 지금 입력을 설명하는 것처럼 보이지 않게 한다 (FR-SCN-016).
 */

export type ImpactReason =
  /** 부를 수 있다. */
  | 'READY'
  /** 인증·사업장 맥락이 없다. */
  | 'NO_CONTEXT'
  /** 확정한 효과가 없다 — 설명할 입력이 없으므로 부르지 않는다 (BR-035). */
  | 'NO_EFFECTS'
  /**
   * 자동 배치 카드다. `executionMonths` 는 "**직접 선택한** 실행 월" 이라
   * (`card.md` §카드 수정) 자동으로 놓인 임시 월을 확정 월로 보낼 수 없다.
   * 대신 `allowedMonths` 를 보내야 하는데 화면에 허용 월 개념이 없고, 계약은 그때를
   * INCOMPLETE 로 규정한다 — 빈 배열로 "허용 월 없음" 을 주장하지 않는다.
   */
  | 'AUTO_SCHEDULE'
  /**
   * 배치가 카드를 옮겨 고른 회차 중 하나가 1년 밖으로 나갔다.
   *
   * <p>남는 회차만 보내면 사장님이 만들지 않은 계획을 설명하게 된다 —
   * `BR-047` 이 "기간 초과를 확인 없이 수정하지 않는다" 고 정했다. 그래서 INCOMPLETE 로 두고
   * 기간 정하기에서 조정하도록 안내한다. `NO_MONTHS` 와 할 일이 다르므로 사유를 나눈다.
   */
  | 'SCHEDULE_OUT_OF_RANGE'
  /** 같은 카드의 반복 회차 겹침. 서로 다른 카드는 독립적으로 처리한다. */
  | 'SCHEDULE_OVERLAP'
  /**
   * 사장님이 실행 시작 월을 하나도 고르지 않았다.
   *
   * <p>`NO_MONTHS` 와 나눈다 — 이쪽은 기간 정하기에서 월을 고르면 풀리고, 저쪽은 기본 예상
   * 자료가 와야 풀린다. 할 일이 다른데 같은 안내를 주면 사장님이 헛수고한다.
   */
  | 'NO_START_MONTHS'
  /** 고른 월은 있는데 `YYYY-MM` 표기를 확인하지 못했다. 빈 배열은 `400 VALIDATION_ERROR` 다. */
  | 'NO_MONTHS'

export interface CardImpactSource {
  context?: ImpactContext | null
  /** 주입용 어댑터. 주면 `context` 보다 우선한다. */
  summarizer?: CardSummarizer
  card: string
  effects: readonly CardImpactEffect[]
  /** `YYYY-MM`. 확인하지 못했으면 빈 배열이다. */
  months: readonly string[]
  scheduleMode?: 'USER_SELECTED' | 'AUTO_PLACED'
  /** 고른 회차를 계약 값으로 옮긴 결과 (`impactRequest`). `READY` 가 아니면 부르지 않는다. */
  scheduleState?: ScheduleState
}

export interface UseCardImpact {
  state: ImpactState
  reason: ImpactReason
  request: () => Promise<void>
}

const usableContext = (c?: ImpactContext | null): c is ImpactContext =>
  !!c && !!c.businessId && !!c.storeId

/** 부를 수 없을 때의 `request`. 화면이 버튼을 감춰도 프로그램 호출로 우회되지 않게 막는다. */
const noRequest = async () => {}

export function useCardImpact({
  context,
  summarizer,
  card,
  effects,
  months,
  scheduleMode = 'USER_SELECTED',
  scheduleState = 'READY',
}: CardImpactSource): UseCardImpact {
  const businessId = context?.businessId
  const storeId = context?.storeId

  const call = useMemo(
    () =>
      summarizer ??
      (usableContext(context) ? createCard09Summarizer(context) : unavailableSummarizer),
    // 문맥은 셸이 매 렌더 새로 만들 수 있다. 객체 동일성이 아니라 값으로 비교한다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [summarizer, businessId, storeId],
  )

  const reason: ImpactReason = !summarizer && !usableContext(context)
    ? 'NO_CONTEXT'
    : effects.length === 0
      ? 'NO_EFFECTS'
      : scheduleMode === 'AUTO_PLACED'
        ? 'AUTO_SCHEDULE'
        : scheduleState === 'OUT_OF_RANGE'
          ? 'SCHEDULE_OUT_OF_RANGE'
          : scheduleState === 'OVERLAPPING_RUNS'
            ? 'SCHEDULE_OVERLAP'
            : scheduleState === 'NO_START_MONTHS'
              ? 'NO_START_MONTHS'
              : months.length === 0
                ? 'NO_MONTHS'
                : 'READY'

  const [state, setState] = useState(IDLE_IMPACT)
  const sequence = useRef(0)
  const pending = useRef<AbortController | null>(null)
  useEffect(() => () => pending.current?.abort(), [])

  /* 사업장·매장이 바뀌면 이전 요약은 **내 것이 아니다**. 입력이 바뀐 `STALE` 과 다르므로
     흐리게 남기지 않고 비우고, 진행 중이던 요청도 끊는다 — 늦게 도착한 이전 매장 응답이
     `requestId` 가 맞아 그대로 반영되는 것을 막는다. */
  useEffect(() => {
    pending.current?.abort()
    pending.current = null
    setState(IDLE_IMPACT)
  }, [businessId, storeId])

  const signature = JSON.stringify([card, effects, months, scheduleMode])
  const key = useMemo(
    () => impactKey(card, effects, months, scheduleMode),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [signature],
  )

  useEffect(() => {
    setState((s) => invalidateImpact(s, key))
  }, [key])

  /* 부를 수 없는 상태로 바뀌면 진행 중 요청을 끊는다 — 그러지 않으면 자동 배치 안내 아래로
     이전 확정 월을 설명한 응답이 정상 결과처럼 도착한다. 끊긴 요청은 resolveImpact 를 타지
     않아 REQUESTING 에 갇히지만, scheduleMode 가 키에 있어 바로 위 invalidate 가 STALE 로 내린다. */
  useEffect(() => {
    if (reason === 'READY') return
    pending.current?.abort()
    pending.current = null
  }, [reason])

  const request = useCallback(async () => {
    pending.current?.abort()
    const controller = new AbortController()
    pending.current = controller
    const id = ++sequence.current
    setState((s) => beginImpact(s, key, id))
    try {
      const result = await call({
        title: card,
        effects,
        scheduleMode,
        executionMonths: months,
        allowedMonths: [],
        signal: controller.signal,
      })
      if (!controller.signal.aborted) setState((s) => resolveImpact(s, id, result))
    } catch {
      if (!controller.signal.aborted) setState((s) => resolveImpact(s, id, null))
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [call, key, card, scheduleMode, signature])

  return { state, reason, request: reason === 'READY' ? request : noRequest }
}
