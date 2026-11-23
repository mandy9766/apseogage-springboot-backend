import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { scenarioEditorApi, type EditorScenario } from './scenarioEditorApi'
import type { DraftScope } from './scenarioDraftStore'
import { placementVersionsKey } from './livePlacementInput'

/**
 * 저장 실패를 사용자에게 설명한다.
 *
 * <h2>왜 문구를 프론트에서 다시 쓰지 않는가</h2>
 * 서버가 이미 `code` 마다 한국어 사용자 문구를 갖고 있다 (`ErrorCode`, API 공통규약 §8.1).
 * 409 는 "다른 곳에서 먼저 변경되었습니다", 422 는 "실행 회차가 겹치거나 …" 처럼 서로 다르다.
 * 여기서 한 번 더 쓰면 서버가 문구를 고쳐도 화면은 옛말을 하고, 둘이 어긋난 순간
 * 어느 쪽이 맞는지 알 수 없게 된다. **구분은 서버가 하고 화면은 전달한다.**
 *
 * `requestId` 를 함께 보여 문의했을 때 로그를 찾을 수 있게 한다 (NFR-016 · NFR-024).
 */
function saveFailureMessage(error: unknown): string {
  if (!(error instanceof ApiError))
    return '저장하지 못했어요. 잠시 후 다시 시도해 주세요.'
  const reason = error.body.message || '현재 입력을 확인하고 다시 시도해 주세요.'
  return `저장하지 못했어요. ${reason}${error.body.requestId ? ` (문의 번호 ${error.body.requestId})` : ''}`
}

/**
 * 실패 사유를 로그에 남긴다 — 예전에는 `catch {}` 가 통째로 버려서
 * 운영에서 "저장하지 못했어요" 만 보이고 원인을 추적할 수단이 없었다 (NFR-024).
 *
 * **응답 본문·카드 제목·금액을 남기지 않는다** (NFR-006 · NFR-008).
 * `ApiError` 가 아닌 경우 `name` 만 남긴다 — Zod 파싱 오류 메시지에는 받은 값이 섞일 수 있다.
 */
function logSaveFailure(error: unknown): void {
  if (error instanceof ApiError) {
    console.error('[scenario-draft] 초안 저장 실패', {
      status: error.status,
      code: error.body.code,
      requestId: error.body.requestId,
    })
    return
  }
  console.error('[scenario-draft] 초안 저장 실패', {
    kind: error instanceof Error ? error.name : typeof error,
  })
}

export function useLiveScenario(
  scope: DraftScope | undefined,
  twinVersion: number | undefined,
  active: boolean,
) {
  const client = useQueryClient()
  const key = ['scenario-draft', scope?.userId, scope?.businessId, scope?.storeId] as const
  const identity = JSON.stringify(key)
  const current = useRef(identity)
  useLayoutEffect(() => {
    current.current = identity
  }, [identity])
  const operation = useRef<AbortController | null>(null)
  const creation = useRef<{
    scope: string
    key: string
    body: { name: string; baseTwinVersion: number }
  } | null>(null)
  const [command, setCommand] = useState<{ scope: string; busy: boolean; error: string | null }>({
    scope: identity,
    busy: false,
    error: null,
  })
  const query = useQuery({
    queryKey: key,
    queryFn: ({ signal }) => scenarioEditorApi.resume(scope!, signal),
    enabled: active && !!scope,
    retry: false,
    staleTime: 0,
    // A background focus refresh must not remount an editor with unsaved input.
    refetchOnWindowFocus: false,
  })
  useEffect(
    () => () => {
      operation.current?.abort()
      operation.current = null
    },
    [identity],
  )
  /**
   * 저장 실패 문구를 내린다.
   *
   * 이 문구는 다음 저장이나 `retry` 전까지 남고, 편집기는 단계를 옮겨도 리마운트되지 않는다.
   * 그래서 한 단계에서 한 번 실패하면 나머지 단계에도 같은 빨간 배너가 따라다녀
   * 실패가 계속되는 것처럼 보인다. 단계를 옮기면 화면이 다른 입력을 묻고 있으므로 내린다.
   *
   * 호출자가 `useEffect` 의존성에 넣으므로 **참조가 안정적이어야 한다** — 매 렌더마다 새 함수면
   * 효과가 매번 돌아 실패 문구가 뜨자마자 사라진다.
   */
  const dismiss = useCallback(
    () => setCommand((value) => (value.error == null ? value : { ...value, error: null })),
    [],
  )
  const draft = active && scope && !query.isError ? (query.data ?? undefined) : undefined
  const own = command.scope === identity
  const execute = async (task: (signal: AbortSignal) => Promise<EditorScenario | null>) => {
    if (!active || !scope || operation.current) return false
    const controller = new AbortController()
    operation.current = controller
    setCommand({ scope: identity, busy: true, error: null })
    try {
      // 저장보다 먼저 출발한 재조회가 나중에 도착하면, 아래 setQueryData 로 올린 새 버전을
      // 옛 버전으로 덮어쓴다. 그러면 다음 저장이 낡은 expectedScenarioVersion 을 보내 409 가 된다.
      // 재조회 자체를 끄지는 않는다 — 다른 탭의 변경을 못 읽으면 409 가 오히려 늘어난다.
      await client.cancelQueries({ queryKey: key })
      const result = await task(controller.signal)
      controller.signal.throwIfAborted()
      if (current.current !== identity) return false
      client.setQueryData(key, result)
      return true
    } catch (error) {
      if (!controller.signal.aborted && current.current === identity) {
        logSaveFailure(error)
        setCommand({ scope: identity, busy: false, error: saveFailureMessage(error) })
      }
      return false
    } finally {
      if (operation.current === controller) {
        operation.current = null
        setCommand((value) => (value.scope === identity ? { ...value, busy: false } : value))
      }
    }
  }
  const begin = async () => {
    if (draft) return true
    if (!scope || !twinVersion || query.isPending || query.isError) return false
    if (creation.current?.scope !== identity)
      creation.current = {
        scope: identity,
        key: crypto.randomUUID(),
        body: { name: '내 계획', baseTwinVersion: twinVersion },
      }
    const saved = creation.current
    return execute(async (signal) => {
      const id = await scenarioEditorApi.create(scope, saved.body, saved.key, signal)
      const created = await scenarioEditorApi.detail(scope, id, signal)
      if (creation.current === saved) creation.current = null
      return created
    })
  }
  return {
    draft,
    loading: active && !!scope && query.isPending,
    busy: own && command.busy,
    error:
      (own && command.error) ||
      (query.isError ? '초안을 불러오지 못했어요. 다시 시도해 주세요.' : null),
    dismiss,
    retry: () => {
      setCommand({ scope: identity, busy: false, error: null })
      return query.refetch()
    },
    begin,
    discard: async (confirmed: boolean) => {
      if (!confirmed || !draft || !scope) return false
      return execute(async (signal) => {
        try {
          await scenarioEditorApi.discard(scope, draft.scenarioId, signal, draft.etag)
        } catch (error) {
          if (
            error instanceof ApiError &&
            error.status === 409 &&
            error.body.code === 'VERSION_CONFLICT' &&
            current.current === identity &&
            !signal.aborted
          ) {
            // Re-read the draft; a saved plan in another tab must never be retried as a deletion.
            await query.refetch()
          }
          throw error
        }
        if (current.current === identity) creation.current = null
        // 지운 초안의 배치 버전은 다시 쓸 곳이 없다 (Spec 2026-09-25 F-11).
        try {
          localStorage.removeItem(placementVersionsKey(scope, draft.scenarioId))
        } catch {
          /* 보관소를 못 쓰면 지울 것도 없다 */
        }
        return null
      })
    },
    save: async (
      task: (draft: EditorScenario, signal: AbortSignal) => Promise<unknown>,
      createIfMissing = false,
    ) => {
      if (!scope) return false
      if (!draft && (!createIfMissing || !(await begin()))) return false
      if (current.current !== identity) return false
      const currentDraft = client.getQueryData<EditorScenario>(key)
      if (!currentDraft) return false
      return execute(async (signal) => {
        await task(currentDraft, signal)
        return scenarioEditorApi.detail(scope, currentDraft.scenarioId, signal)
      })
    },
  }
}
