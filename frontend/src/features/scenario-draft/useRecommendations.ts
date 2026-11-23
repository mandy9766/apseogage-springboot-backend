import { ApiError } from '@/shared/api'
import { useEffect, useRef, useState } from 'react'
import {
  recommendationApi,
  type RecommendationResult,
} from './recommendationApi'
import type { PlacementLayout } from './livePlacementInput'
import { operatingPolicyInput } from './editorInput'
import type { DraftScope } from './scenarioDraftStore'
import type { EditorScenario } from './scenarioEditorApi'
function delay(signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    const abort = () => {
      clearTimeout(timer)
      reject(signal.reason ?? new DOMException('Aborted', 'AbortError'))
    }
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', abort)
      resolve()
    }, 2000)
    signal.addEventListener('abort', abort, { once: true })
    if (signal.aborted) abort()
  })
}
/**
 * 배치 추천 탐색 (CARD-06 → JOB-01 → OPT-02).
 *
 * <p>`searchKey` 는 탐색 결과를 바꾸는 입력(운영 유형·카드 구성·효과)이다. 판을 초안에 올리면 초안 버전은
 * 오르지만 이 값은 그대로라 받아 둔 1등이 남는다 (Spec 2026-09-25-placement-recommendation-flow F-3).
 * 결과는 탐색한 순간의 판(`basis`)과 함께 둔다 — 화면은 이것으로 "이전 조건 추천" 여부를 가린다.
 */
export function useRecommendations(scope: DraftScope, draft: EditorScenario, searchKey: string) {
  const identity = JSON.stringify([scope, draft.scenarioId, draft.twinVersion, searchKey])
  const active = useRef<AbortController | null>(null)
  const retry = useRef<{ fingerprint: string; key: string; jobId?: string }>()
  const [value, setValue] = useState<{
    identity: string
    busy: boolean
    message: string
    result: RecommendationResult | null
    type: string
    error: string | null
    jobId?: string
    basis?: PlacementLayout
  }>({ identity, busy: false, message: '', result: null, type: '', error: null })
  useEffect(
    () => () => {
      active.current?.abort()
      active.current = null
      retry.current = undefined
    },
    [identity],
  )
  const current = value.identity === identity ? value : null
  const request = async (type: string, basis?: PlacementLayout) => {
    if (active.current) return
    const percent = (draft.operatingPolicy?.reserveRatio ?? 0.3) * 100
    const policy = operatingPolicyInput(type, percent)
    const controller = new AbortController()
    active.current = controller
    // 같은 조건이라도 판을 올려 초안 버전이 바뀌었으면 새 탐색이다 — 옛 Job 을 재사용하지 않는다.
    const fingerprint = identity + draft.scenarioVersion + JSON.stringify(policy)
    if (retry.current?.fingerprint !== fingerprint)
      retry.current = { fingerprint, key: crypto.randomUUID() }
    const attempt = retry.current
    setValue({
      identity,
      busy: true,
      result: null,
      type,
      error: null,
      message: '추천 배치를 계산하고 있어요.',
      jobId: attempt.jobId,
      basis,
    })
    try {
      const a = attempt.jobId
        ? { jobId: attempt.jobId }
        : await recommendationApi.start(scope, draft, policy, attempt.key, controller.signal)
      controller.signal.throwIfAborted()
      let optId = 'optimizationId' in a ? a.optimizationId : undefined
      if ('jobId' in a) {
        attempt.jobId = a.jobId
        for (;;) {
          const j = await recommendationApi.job(scope, draft, a.jobId, controller.signal)
          controller.signal.throwIfAborted()
          if (j.status === 'FAILED' || j.status === 'CANCELLED') {
            retry.current = undefined
            throw Error(
              j.status === 'CANCELLED'
                ? '추천 계산을 취소했어요.'
                : '추천 계산에 실패했어요. 조건과 자료를 확인한 뒤 다시 시도해 주세요.',
            )
          }
          if (j.status === 'SUCCEEDED') {
            if (!j.resultRef) throw Error('추천 결과가 아직 확인되지 않아요.')
            optId = j.resultRef.id
            break
          }
          setValue((v) => ({
            ...v,
            jobId: a.jobId,
            message:
              j.progress?.unit === 'CANDIDATE'
                ? `후보 ${j.progress.processedCount}개 평가 중${j.progress.totalCount == null ? '' : ` / ${j.progress.totalCount}개`}`
                : '추천 계산을 기다리고 있어요.',
          }))
          await delay(controller.signal)
        }
      }
      if (!optId) throw Error('추천 결과를 확인하지 못했어요.')
      const result = await recommendationApi.result(scope, draft, optId, controller.signal)
      controller.signal.throwIfAborted()
      setValue({ identity, busy: false, message: '', result, type, error: null, basis })
    } catch (e) {
      if (!controller.signal.aborted)
        setValue((v) => ({
          ...v,
          busy: false,
          error:
            e instanceof ApiError
              ? ({
                  NO_SEARCHABLE_VARIABLE:
                    '시작 달을 맡긴 카드가 없어요. 실행 월·기간에서 위임과 허용 월을 확인해 주세요.',
                  NO_VALID_PLACEMENT:
                    '현금 부족 없는 배치를 찾지 못했어요. 금액·허용 월·고정 조건을 확인해 주세요.',
                  VERSION_CONFLICT: '추천 기준이 달라졌어요. 저장된 초안을 다시 확인해 주세요.',
                  INCOMPLETE_CARD_EXISTS: '카드 금액·기간·효과를 먼저 확인해 주세요.',
                  SEARCH_SPACE_TOO_LARGE: '탐색할 배치가 너무 많아요. 허용 월을 좁혀 주세요.',
                }[e.body.code] ?? '추천 요청을 완료하지 못했어요. 잠시 후 다시 확인해 주세요.')
              : e instanceof Error
                ? e.message
                : '추천을 불러오지 못했어요.',
        }))
    } finally {
      if (active.current === controller) active.current = null
    }
  }
  const cancel = async () => {
    if (!current?.jobId) return
    try {
      await recommendationApi.cancel(scope, current.jobId, new AbortController().signal)
      setValue((v) => v.identity !== identity || v.jobId !== current.jobId ? v : ({
        ...v,
        message: '취소 요청을 보냈어요. 실제 중단 여부를 확인하고 있어요.',
      }))
    } catch {
      setValue((v) => v.identity !== identity || v.jobId !== current.jobId ? v : ({
        ...v,
        error: '취소 요청을 확인하지 못했어요. 계산 상태를 계속 확인합니다.',
      }))
    }
  }
  return {
    busy: current?.busy ?? false,
    message: current?.message ?? '',
    error: current?.error,
    result: current?.result,
    basis: current?.basis,
    request,
    cancel: current?.jobId ? cancel : undefined,
  }
}
