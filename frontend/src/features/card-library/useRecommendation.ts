import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { createCard10Recommender, unavailableRecommender, type ClassifierContext } from './api'
import type { CardRecommender } from './model'
import {
  IDLE_RECOMMENDATION,
  beginRecommendation,
  invalidateRecommendation,
  resolveRecommendation,
  type RecommendationKey,
  type RecommendationState,
} from './recommendation'

/**
 * CARD-10 추천 요청의 **구동부**. 상태 전이는 `recommendation.ts` 가, 호출은 `api.ts` 가 한다.
 *
 * <h2>왜 훅으로 나왔는가</h2>
 * 이 절차(이전 요청 취소 → `requestId` 발급 → `begin` → `await` → `resolve`)는
 * `CardRecommendationPanel` 안에 있었다. 나비효과 모달이 **두 번째 사용처**가 되면서
 * 한 곳으로 옮겼다. 두 벌로 두면 늦은 응답 폐기나 취소 처리가 한쪽에서만 어긋난다.
 *
 * <h2>없는 문맥으로 호출하지 않는다</h2>
 * `businessId`·`storeId` 가 비면 `/businesses//stores//…` 로 요청이 나간다. 문맥이
 * 온전하지 않으면 호출 자체를 만들지 않고 `unavailableRecommender` 로 간다 — 서버에
 * 빈 경로를 묻지 않으며, 화면은 직접 입력 경로를 그대로 쓴다 (FR-AI-013).
 */

export type DirectEffects = Parameters<CardRecommender>[0]['directEffects']

export interface RecommendationSource {
  /** 인증·사업장 맥락. 불완전하면 호출을 만들지 않는다. */
  context?: ClassifierContext | null
  /** 주입용 어댑터. 주면 `context` 보다 우선한다. */
  recommender?: CardRecommender
  /** 프리셋이면 `presetId`, 직접 입력 카드면 `null` 이고 `title` 이 근거가 된다. */
  presetId?: string | null
  title: string
  directEffects: DirectEffects
}

export interface UseRecommendation {
  state: RecommendationState
  /** 문맥도 어댑터도 없어 호출을 만들 수 없다. 화면은 버튼을 막고 안내를 낸다. */
  unavailable: boolean
  request: () => Promise<void>
}

/** 빈 문자열 ID 로 경로를 만들지 않기 위한 판정이다. */
const usableContext = (c?: ClassifierContext | null): c is ClassifierContext =>
  !!c && !!c.businessId && !!c.storeId && typeof c.twinVersion === 'number'

export function useRecommendation({
  context,
  recommender,
  presetId,
  title,
  directEffects,
}: RecommendationSource): UseRecommendation {
  const businessId = context?.businessId
  const storeId = context?.storeId
  const twinVersion = context?.twinVersion

  const call = useMemo(
    () =>
      recommender ??
      (usableContext(context) ? createCard10Recommender(context) : unavailableRecommender),
    // 문맥은 셸이 매 렌더 새로 만들 수 있다. 객체 동일성이 아니라 값으로 비교한다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [recommender, businessId, storeId, twinVersion],
  )

  const [state, setState] = useState(IDLE_RECOMMENDATION)
  const sequence = useRef(0)
  const pending = useRef<AbortController | null>(null)
  useEffect(() => () => pending.current?.abort(), [])

  /* 사업장·매장이 바뀌면 이전 결과는 `STALE` 이 아니라 **내 것이 아니다**. 흐리게 남기지 않고
     비우고, 진행 중이던 요청도 끊는다 — 그러지 않으면 늦게 도착한 이전 매장 응답이
     `requestId` 가 맞아 그대로 반영된다. 요청 경로와 근거가 사업장·매장에 묶여 있다.
     `RecommendationKey`(카드·효과·twinVersion)에는 두 ID 가 없어 키 비교로는 걸리지 않는다. */
  useEffect(() => {
    pending.current?.abort()
    pending.current = null
    setState(IDLE_RECOMMENDATION)
  }, [businessId, storeId])

  // 카드·효과·twinVersion 셋이 요청 컨텍스트다 (CARD-10 §4). 값으로 비교한다.
  const signature = JSON.stringify([presetId ?? title, directEffects, twinVersion ?? 0])
  const key = useMemo<RecommendationKey>(
    () => ({
      card: presetId ?? title,
      effects: directEffects.map((effect) => JSON.stringify(effect)),
      twinVersion: twinVersion ?? 0,
    }),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [signature],
  )

  /* 컨텍스트가 바뀌면 이전 추천은 STALE 이다 (FR-SCN-016). 지우지 않고 남겨 둔다 —
     효과를 하나 더한 순간 화면이 비면 무엇을 보고 있었는지 잃는다. */
  useEffect(() => {
    setState((s) => invalidateRecommendation(s, key))
  }, [key])

  const request = useCallback(async () => {
    pending.current?.abort()
    const controller = new AbortController()
    pending.current = controller
    const id = ++sequence.current
    setState((s) => beginRecommendation(s, key, id))
    try {
      const result = await call({
        presetId: presetId ?? null,
        customTitle: presetId ? null : title,
        directEffects,
        signal: controller.signal,
      })
      if (!controller.signal.aborted) setState((s) => resolveRecommendation(s, id, result))
    } catch {
      // 취소는 어댑터가 AbortError 로 던진다. 그때는 늦은 응답이므로 상태를 건드리지 않는다.
      if (!controller.signal.aborted) setState((s) => resolveRecommendation(s, id, null))
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [call, key, presetId, title, signature])

  return { state, request, unavailable: !recommender && !usableContext(context) }
}
