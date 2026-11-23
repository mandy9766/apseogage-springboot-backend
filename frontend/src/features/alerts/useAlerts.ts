import { useEffect, useRef } from 'react'
import { useMutation, useMutationState, useQuery, useQueryClient } from '@tanstack/react-query'
import { create } from 'zustand'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import {
  alertsApi,
  type AlertDetail,
  type AlertFilters,
  type AlertList,
  type PreferenceInput,
} from './api'

function scopeNow() {
  return JSON.stringify([
    useSession.getState().user?.userId ?? null,
    useSelectedBusiness.getState().businessId,
  ])
}
function useScope() {
  const userId = useSession((s) => s.user?.userId ?? null)
  const businessId = useSelectedBusiness((s) => s.businessId)
  return {
    businessId,
    enabled: !!userId && !!businessId,
    key: ['notifications', userId, businessId],
    id: JSON.stringify([userId, businessId]),
  }
}
const selection = create<{
  scope: string | null
  alertId: string | null
  select: (scope: string, alertId: string | null) => void
}>((set) => ({ scope: null, alertId: null, select: (scope, alertId) => set({ scope, alertId }) }))
useSession.subscribe((state, previous) => {
  if (state.user?.userId !== previous.user?.userId)
    selection.setState({ scope: null, alertId: null })
})
useSelectedBusiness.subscribe((state, previous) => {
  if (state.businessId !== previous.businessId) selection.setState({ scope: null, alertId: null })
})

/** Mutation completion is scoped even when a transport ignores AbortSignal. No optimistic consent/read. */
function useScopedMutation<T, V>(
  run: (businessId: string, value: V, signal: AbortSignal) => Promise<T>,
  success: (value: T, input: V) => void,
  kind = 'read',
) {
  const scope = useScope()
  const controllers = useRef(new Set<AbortController>())
  const mutation = useMutation({
    mutationKey: [...scope.key, kind],
    retry: false,
    mutationFn: async (input: V) => {
      if (!scope.enabled || !scope.businessId) throw new Error('가게를 선택해 주세요.')
      const controller = new AbortController()
      controllers.current.add(controller)
      try {
        const data = await run(scope.businessId, input, controller.signal)
        if (controller.signal.aborted || scopeNow() !== scope.id)
          throw new DOMException('Scope changed', 'AbortError')
        success(data, input)
        return data
      } finally {
        controllers.current.delete(controller)
      }
    },
  })
  const reset = mutation.reset
  useEffect(() => {
    reset()
    const active = controllers.current
    return () => {
      active.forEach((c) => c.abort())
      active.clear()
    }
  }, [scope.id, reset])
  return mutation
}

export function useAlerts(filters: AlertFilters = {}) {
  const scope = useScope()
  const client = useQueryClient()
  const selected = selection()
  const selectedId = selected.scope === scope.id ? selected.alertId : null
  const readStates = useMutationState({
    filters: { mutationKey: [...scope.key, 'read'] },
    select: (mutation) => ({ status: mutation.state.status, at: mutation.state.submittedAt }),
  })
  const latestRead = readStates.reduce<(typeof readStates)[number] | undefined>(
    (latest, state) => (!latest || state.at >= latest.at ? state : latest),
    undefined,
  )
  const list = useQuery({
    queryKey: [...scope.key, 'list', { page: 0, ...filters }],
    queryFn: ({ signal }) => alertsApi.list(scope.businessId!, filters, signal),
    enabled: scope.enabled,
    retry: false,
    staleTime: 15_000,
  })
  const detail = useQuery({
    queryKey: [...scope.key, 'detail', selectedId],
    queryFn: ({ signal }) => alertsApi.detail(scope.businessId!, selectedId!, signal),
    enabled: scope.enabled && !!selectedId,
    retry: false,
    staleTime: 15_000,
  })
  function updateRead(unreadCount: number, id?: string) {
    client.setQueriesData<AlertList>({ queryKey: [...scope.key, 'list'] }, (old) =>
      old
        ? {
            ...old,
            unreadCount,
            content: old.content.map((a) => (!id || a.alertId === id ? { ...a, read: true } : a)),
          }
        : old,
    )
    client.setQueriesData<AlertDetail>({ queryKey: [...scope.key, 'detail'] }, (old) =>
      old && (!id || old.alertId === id) ? { ...old, read: true } : old,
    )
    void client.invalidateQueries({ queryKey: [...scope.key, 'list'] })
  }
  const markRead = useScopedMutation(alertsApi.read, (data) =>
    updateRead(data.unreadCount, data.alertId),
  )
  const markAll = useScopedMutation(
    (businessId, _input: void, signal) => alertsApi.readAll(businessId, signal),
    (data) => updateRead(data.unreadCount),
  )
  return {
    list,
    detail,
    selectedId,
    selectAlert: (id: string | null) => selected.select(scope.id, id),
    markRead,
    markAll,
    readError: latestRead?.status === 'error',
    enabled: scope.enabled,
    scopeId: scope.id,
  }
}

/** 카드마다 그래프 근거를 읽는다. 펼친 알림 상세와 같은 캐시다. GET 은 읽음 처리를 하지 않는다. */
export function useAlertDetail(alertId: string) {
  const scope = useScope()
  return useQuery({
    queryKey: [...scope.key, 'detail', alertId],
    queryFn: ({ signal }) => alertsApi.detail(scope.businessId!, alertId, signal),
    enabled: scope.enabled,
    retry: false,
    staleTime: 15_000,
  })
}

export function useAlertPreferences({ alwaysEnableInApp = false } = {}) {
  const scope = useScope()
  const client = useQueryClient()
  const activationAttempt = useRef<string | null>(null)
  const key = [...scope.key, 'preferences']
  const query = useQuery({
    queryKey: key,
    queryFn: ({ signal }) => alertsApi.preferences(scope.businessId!, signal),
    enabled: scope.enabled,
    retry: false,
    staleTime: 15_000,
  })
  const save = useScopedMutation(
    async (businessId, input: PreferenceInput, signal) => {
      const data = await alertsApi.save(businessId,
        alwaysEnableInApp ? { ...input, inAppAlertEnabled: true } : input, signal)
      if (alwaysEnableInApp && data.inAppAlertEnabled !== true)
        throw new Error('앱 알림 설정이 적용되지 않았어요. 다시 시도해 주세요.')
      return data
    },
    (data) => {
      client.setQueryData(key, data)
    },
    'preferences-write',
  )
  const saved = query.data
  const mutate = save.mutate
  useEffect(() => { activationAttempt.current = null }, [scope.id])
  const canActivate = alwaysEnableInApp && scope.enabled && query.isSuccess && !query.isFetching
    && !query.isError && saved?.inAppAlertEnabled === false && !save.isPending
  const activateInApp = () => {
    if (!canActivate || !saved) return
    activationAttempt.current = scope.id
    // Omit typeSettings: the API preserves existing choices under its row lock.
    mutate({ autoReevaluationEnabled: saved.autoReevaluationEnabled, inAppAlertEnabled: true })
  }
  useEffect(() => {
    if (!canActivate || !saved || activationAttempt.current === scope.id) return
    activationAttempt.current = scope.id
    mutate({ autoReevaluationEnabled: saved.autoReevaluationEnabled, inAppAlertEnabled: true })
  }, [canActivate, saved, scope.id, mutate])
  const inAppReady = scope.enabled && query.isSuccess && !query.isError
    && saved?.inAppAlertEnabled === true
  return { query, save, enabled: scope.enabled, scopeId: scope.id, inAppReady, activateInApp }
}
export type { PreferenceInput }
