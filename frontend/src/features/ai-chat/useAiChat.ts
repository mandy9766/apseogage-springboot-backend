import { useLayoutEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { useSession } from '@/features/auth'
import { businessApi, useSelectedBusiness } from '@/features/business'
import { aiChatApi, type ChatAnswer, type ChatContext, type ChatScope, type ChatTurn, type ChatPlanItem } from './api'

export type ChatMessage =
  { kind: 'user'; content: string } | { kind: 'answer'; response: ChatAnswer; context: ChatContext }

export function chatFailure(error: unknown): string {
  if (error instanceof ApiError) {
    const messages: Record<string, string> = {
      TWIN_NOT_READY:
        '확정된 가게 데이터가 아직 없습니다. 데이터 준비가 끝난 뒤 다시 확인해 주세요.',
      VERSION_CONFLICT:
        '질문의 기준 데이터가 바뀌었습니다. 최신 기준을 확인한 뒤 질문을 다시 보내 주세요.',
      RESOURCE_NOT_FOUND: '선택한 가게나 매장에 접근할 수 없습니다. 가게 선택을 확인해 주세요.',
      UNAUTHORIZED: '로그인이 필요합니다. 다시 로그인해 주세요.',
      QUESTION_OUT_OF_SCOPE:
        '이 질문은 지원하는 범위를 벗어납니다. 가게 매출·비용, 저장한 계획, 조회 가능한 상권 자료에 대해 질문해 주세요.',
      AI_CAPABILITY_UNAVAILABLE:
        '질문에 필요한 자료를 사용할 수 없습니다. 연결 상태와 질문 범위를 확인해 주세요.',
      AI_RATE_LIMITED: 'AI 질문 사용량이 초과되었습니다. 잠시 후 다시 보내 주세요.',
      AI_UNAVAILABLE: '지금은 AI 응답을 받을 수 없습니다. 잠시 후 다시 시도해 주세요.',
      VALIDATION_ERROR: '질문과 기준 데이터를 확인해 주세요. 질문은 1,000자까지 보낼 수 있습니다.',
    }
    return messages[error.body.code] ?? '질문을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.'
  }
  return '서버에 연결하지 못했습니다. 연결 상태를 확인하고 다시 시도해 주세요.'
}

/** Only session text, at most ten recent turns and 4,000 characters (AI-11). */
export function recentHistory(messages: ChatMessage[]): ChatTurn[] {
  const turns: ChatTurn[] = messages
    .flatMap((message): ChatTurn[] => {
      if (message.kind === 'user') return [{ role: 'USER', content: message.content }]
      return message.response.answerStatus === 'VERIFIED' && message.response.answer
        ? [{ role: 'ASSISTANT', content: message.response.answer }]
        : []
    })
    .slice(-10)
  while (turns.reduce((sum, turn) => sum + turn.content.length, 0) > 4000) turns.shift()
  return turns
}

/**
 * 직전 답변의 가정 계산 계획 바구니(collect.items). 서버가 이번 질문과 합쳐 바구니를 잇는다 —
 * "월 30만원" 처럼 계획 이름이 없는 답에서 앞 계획이 빠지지 않게 (Spec 2026-09-27-chat-plan-basket).
 * 바로 앞 답변이 가정 계산일 때만 보낸다.
 */
export function recentPlan(messages: ChatMessage[]): ChatPlanItem[] {
  const last = messages[messages.length - 1]
  if (!last || last.kind !== 'answer') return []
  const collect = last.response.collect
  if (!collect || collect.tool !== 'WHAT_IF_SIMULATE') return []
  const items = collect.items?.length ? collect.items : [collect]
  return items.slice(0, 5).map((item) => ({
    presetId: item.presetId ?? null,
    title: item.title ?? null,
    amount: item.amount ?? null,
    startMonth: item.startMonth ?? null,
    durationMonths: item.durationMonths ?? null,
  }))
}

interface Failure {
  message: string
  question: string
  history: ChatTurn[]
  plan: ChatPlanItem[]
  retryable: boolean
}
interface Conversation {
  scopeId: string
  messages: ChatMessage[]
  pending: boolean
  failure: Failure | null
}
const empty = (scopeId: string): Conversation => ({
  scopeId,
  messages: [],
  pending: false,
  failure: null,
})

export function useAiChat() {
  const userId = useSession((s) => s.user?.userId ?? null)
  const authenticated = useSession((s) => !!s.accessToken)
  const businessId = useSelectedBusiness((s) => s.businessId)
  const businesses = useQuery({
    queryKey: ['ai-chat-businesses', userId, businessId],
    queryFn: ({ signal }) => businessApi.listAll(signal),
    enabled: authenticated && !!userId && !!businessId,
    staleTime: 0,
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
  })
  const storeId =
    businesses.data?.content?.find((b) => b.businessId === businessId)?.primaryStoreId ?? null
  const scope: ChatScope | null =
    authenticated && userId && businessId && storeId && !businesses.error
      ? { userId, businessId, storeId }
      : null
  const scopeId = JSON.stringify([authenticated, userId, businessId, storeId])
  const context = useQuery({
    queryKey: ['ai-chat-context', userId, businessId, storeId],
    queryFn: ({ signal }) => aiChatApi.context(scope!, signal),
    enabled: !!scope && !businesses.isFetching,
    staleTime: 0,
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
  })
  const [conversation, setConversation] = useState<Conversation>(() => empty(scopeId))
  const lifecycle = useRef({ generation: 0 })
  const controller = useRef<AbortController | null>(null)
  const liveScope = useRef(scopeId)
  const state = conversation.scopeId === scopeId ? conversation : empty(scopeId)
  // Reset before children render, so returning to a previous shop cannot restore its chat.
  if (conversation.scopeId !== scopeId) setConversation(empty(scopeId))

  function clear() {
    lifecycle.current.generation++
    controller.current?.abort()
    controller.current = null
    setConversation(empty(scopeId))
  }
  useLayoutEffect(() => {
    const current = lifecycle.current
    current.generation++
    liveScope.current = scopeId
    controller.current?.abort()
    controller.current = null
    return () => {
      current.generation++
      controller.current?.abort()
      controller.current = null
    }
  }, [scopeId])

  const basis = context.data?.basis
  const ready =
    !!scope &&
    !businesses.isFetching &&
    !context.isFetching &&
    !context.error &&
    !!context.data &&
    Number.isSafeInteger(basis?.twinVersion) &&
    (basis?.twinVersion ?? 0) > 0
  const loading =
    !!userId && authenticated && !!businessId && (businesses.isFetching || context.isFetching)
  let notice: string | null = null
  if (!authenticated || !userId) notice = '로그인한 뒤 질문할 수 있습니다.'
  else if (!businessId) notice = '질문할 가게를 먼저 선택해 주세요.'
  else if (businesses.error) notice = chatFailure(businesses.error)
  else if (!businesses.isPending && !storeId) notice = '선택한 가게에 등록된 대표 매장이 없습니다.'
  else if (context.error) notice = chatFailure(context.error)
  else if (context.data && !ready && !loading)
    notice = '질문의 기준 데이터를 확인할 수 없습니다. 다시 확인해 주세요.'

  function send(raw: string, retry?: Failure): boolean {
    const content = raw.trim()
    const captured = context.data
    if (!content || content.length > 1000 || !ready || !scope || !captured || controller.current)
      return false
    const requestScope = scope
    const requestScopeId = scopeId
    const requestGeneration = lifecycle.current.generation
    const abort = new AbortController()
    controller.current = abort
    const history = retry?.history ?? recentHistory(state.messages)
    const plan = retry?.plan ?? recentPlan(state.messages)
    const messages = retry
      ? state.messages
      : [...state.messages, { kind: 'user' as const, content }]
    setConversation({ scopeId, messages, pending: true, failure: null })
    const stillCurrent = () =>
      !abort.signal.aborted &&
      lifecycle.current.generation === requestGeneration &&
      liveScope.current === requestScopeId &&
      useSession.getState().user?.userId === requestScope.userId &&
      !!useSession.getState().accessToken &&
      useSelectedBusiness.getState().businessId === requestScope.businessId
    void (async () => {
      try {
        const response = await aiChatApi.ask(
          requestScope,
          {
            content,
            // 기준 계획은 AI-14 가 골라 준다. 화면이 scenarioId 를 알 방법이 없어
            // 계획 질문이 구조적으로 불가능했다 (S15P21A308-451).
            // 여기서 다시 고르지 않는다 — 두 곳에서 고르면 답변의 기준과 화면의
            // 표시가 어긋난다.
            scenarioId: captured.scenario?.scenarioId ?? null,
            expectedBasis: {
              twinVersion: captured.basis.twinVersion,
              scenarioVersion: captured.basis.scenarioVersion ?? null,
            },
            // 켜 둔다고 아무 때나 외부를 조회하지 않는다. 허용은 모델이 그 Tool 을
            // 고를 수 있게 할 뿐이고, 무관한 질문에서는 고르지 않는다. 기본 꺼짐
            // 체크박스는 "동네 평균보다 높아?" 를 빈손으로 답하게 만들었다.
            allowExternalSources: captured.externalSourcesAvailable ?? false,
            history,
            ...(plan.length ? { plan } : {}),
          },
          abort.signal,
        )
        if (!stillCurrent()) return
        // Missing or changed basis is not a verified answer for the visible question.
        if (
          response.basis?.twinVersion !== captured.basis.twinVersion ||
          !['VERIFIED', 'UNAVAILABLE', 'DISCARDED'].includes(response.answerStatus)
        )
          throw new ApiError(409, {
            code: 'VERSION_CONFLICT',
            message: '기준 불일치',
            requestId: '',
          })
        setConversation({
          scopeId: requestScopeId,
          messages: [...messages, { kind: 'answer', response, context: captured }],
          pending: false,
          failure: null,
        })
      } catch (error) {
        if (!stillCurrent()) return
        const code = error instanceof ApiError ? error.body.code : null
        setConversation({
          scopeId: requestScopeId,
          messages,
          pending: false,
          failure: {
            message: chatFailure(error),
            question: content,
            history,
            plan,
            retryable: ![
              'QUESTION_OUT_OF_SCOPE',
              'AI_CAPABILITY_UNAVAILABLE',
              'VALIDATION_ERROR',
              'RESOURCE_NOT_FOUND',
              'UNAUTHORIZED',
            ].includes(code ?? ''),
          },
        })
        if (code === 'VERSION_CONFLICT' || code === 'TWIN_NOT_READY') await context.refetch()
      } finally {
        if (controller.current === abort) controller.current = null
      }
    })()
    return true
  }

  return {
    scopeId,
    messages: state.messages,
    pending: state.pending,
    failure: state.failure,
    context: ready ? context.data : undefined,
    ready,
    loading,
    notice,
    canRetryContext: !!userId && authenticated && !!businessId,
    retryContext: () => (businesses.error || !storeId ? businesses.refetch() : context.refetch()),
    send,
    retry: () => state.failure && send(state.failure.question, state.failure),
    clear,
  }
}
