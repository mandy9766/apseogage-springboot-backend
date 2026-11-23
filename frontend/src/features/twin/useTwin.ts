import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useSession } from '@/features/auth/session'
import { businessApi, useSelectedBusiness } from '@/features/business'
import { twinApi } from './api'
import { twinScopeKey, type TwinScope, type Twin, type Baseline } from './model'
import { clearVersionCursor, versionCursor } from './selection'

// These GETs are not atomic: the worker can finish after the Twin read but before
// the baseline read. Keep both server representations and reconcile at the same
// version, using the existing polling budget rather than inventing readiness.
function completionNeedsReconciliation({ twin, baseline }: { twin: Twin; baseline: Baseline }) {
  const twinStatus = twin.calculation?.status
  const baselineStatus = baseline.calculation?.status
  return (
    (twinStatus === 'SUCCEEDED' || baselineStatus === 'SUCCEEDED') &&
    (twinStatus !== baselineStatus || twin.simulationReady !== baseline.simulationReady)
  )
}
function needsCalculationRefresh(pair: { twin: Twin; baseline: Baseline }) {
  return (
    [pair.twin.calculation?.status, pair.baseline.calculation?.status].some(
      (status) => status === 'PENDING' || status === 'RUNNING',
    ) || completionNeedsReconciliation(pair)
  )
}

export function useTwinScope(enabled = true) {
  const userId = useSession((s) => s.user?.userId)
  const authenticated = useSession((s) => !!s.accessToken)
  const businessId = useSelectedBusiness((s) => s.businessId)
  const businesses = useQuery({
    queryKey: ['twin-businesses', userId, businessId],
    queryFn: ({ signal }) => businessApi.listAll(signal),
    enabled: enabled && authenticated && !!userId && !!businessId,
    retry: false,
    staleTime: 30_000,
  })
  const storeId = businesses.data?.content?.find((b) => b.businessId === businessId)?.primaryStoreId
  const scope: TwinScope | undefined =
    enabled && authenticated && userId && businessId && storeId && !businesses.error
      ? { userId, businessId, storeId }
      : undefined
  return {
    scope,
    businesses,
    pending: enabled && authenticated && !!businessId && businesses.isPending,
  }
}
export function useTwin(enabled = true) {
  const client = useQueryClient()
  const [, rerender] = useState(0)
  const [retrying, setRetrying] = useState(false)
  const [retryError, setRetryError] = useState<string>()
  const [delayed, setDelayed] = useState(false)
  const [pollEpoch, setPollEpoch] = useState(0)
  const retryController = useRef<AbortController>()
  const frozenCurrent = useRef<{ identity: string; version: number }>()
  const context = useTwinScope(enabled)
  const { scope } = context
  const version = scope ? versionCursor(scope) : undefined
  const identity = scope ? `${twinScopeKey(scope)}:${version ?? 'current'}` : ''
  const currentIdentity = useRef(identity)
  currentIdentity.current = identity
  useEffect(
    () => () => {
      retryController.current?.abort()
    },
    [identity],
  )
  const query = useQuery({
    queryKey: ['twin', scope?.userId, scope?.businessId, scope?.storeId, version ?? 'current'],
    enabled: !!scope,
    retry: false,
    refetchOnWindowFocus: false,
    queryFn: async ({ signal }) => {
      const selected =
        version ??
        (frozenCurrent.current?.identity === identity ? frozenCurrent.current.version : undefined)
      const twin =
        selected === undefined
          ? await twinApi.current(scope!, signal)
          : await twinApi.version(scope!, selected, signal)
      signal.throwIfAborted()
      if (currentIdentity.current === identity)
        frozenCurrent.current = { identity, version: twin.twinVersion! }
      const baseline = await twinApi.baseline(scope!, twin.twinVersion!, signal)
      signal.throwIfAborted()
      if (twin.asOf !== baseline.asOf || twin.baseDate !== baseline.baseDate)
        throw new Error('분석 기준이 일치하지 않아요.')
      return { twin, baseline }
    },
  })
  const data = scope && !query.error ? query.data : undefined
  const calculationReconciling = !!data && completionNeedsReconciliation(data)
  const active = !!data && needsCalculationRefresh(data)
  useEffect(() => {
    setDelayed(false)
    setRetryError(undefined)
    setRetrying(false)
    if (!scope || !active || !data) return
    const frozenVersion = data.twin.twinVersion!
    let cancelled = false
    let timer: ReturnType<typeof setTimeout>
    const controller = new AbortController()
    let attempts = 0
    const poll = async () => {
      try {
        const twin = await twinApi.version(scope, frozenVersion, controller.signal)
        if (cancelled || currentIdentity.current !== identity) return
        const baseline = await twinApi.baseline(scope, frozenVersion, controller.signal)
        if (cancelled || currentIdentity.current !== identity) return
        if (twin.asOf !== baseline.asOf || twin.baseDate !== baseline.baseDate)
          throw new Error('분석 기준이 일치하지 않아요.')
        client.setQueryData(
          ['twin', scope.userId, scope.businessId, scope.storeId, version ?? 'current'],
          { twin, baseline },
        )
        if (!needsCalculationRefresh({ twin, baseline })) return
      } catch {
        if (cancelled) return
      }
      if (++attempts >= 30) setDelayed(true)
      else timer = setTimeout(poll, 2000)
    }
    timer = setTimeout(poll, 2000)
    return () => {
      cancelled = true
      controller.abort()
      clearTimeout(timer)
    }
    // The polling budget belongs to scope/version + one explicit refresh, not each response.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [identity, active, client, data?.twin.twinVersion, pollEpoch])
  const selectVersion = (next: number) => {
    if (!scope) return
    versionCursor(scope, next)
    rerender((n) => n + 1)
    void client.invalidateQueries({
      queryKey: ['twin', scope.userId, scope.businessId, scope.storeId],
    })
  }
  /**
   * 고정을 놓고 최신으로 돌아간다.
   *
   * 고정이 풀리면 `queryKey` 의 버전이 `'current'` 가 되어 `twins/current` 를 읽는다 —
   * 새 요청 경로를 만들지 않는다.
   */
  const viewLatestVersion = () => {
    if (!scope) return
    clearVersionCursor(scope)
    rerender((n) => n + 1)
    void client.invalidateQueries({
      queryKey: ['twin', scope.userId, scope.businessId, scope.storeId],
    })
  }
  const retryCalculation = async () => {
    if (!scope || !data || (retryController.current && !retryController.current.signal.aborted))
      return
    const captured = identity
    const v = data.twin.twinVersion!
    const controller = new AbortController()
    retryController.current = controller
    setRetrying(true)
    setRetryError(undefined)
    try {
      await twinApi.retryBaseline(scope, v, controller.signal)
      if (controller.signal.aborted || currentIdentity.current !== captured) return
      const twin = await twinApi.version(scope, v, controller.signal)
      if (controller.signal.aborted || currentIdentity.current !== captured) return
      const baseline = await twinApi.baseline(scope, v, controller.signal)
      if (controller.signal.aborted || currentIdentity.current !== captured) return
      if (twin.asOf !== baseline.asOf || twin.baseDate !== baseline.baseDate)
        throw new Error('분석 기준이 일치하지 않아요.')
      client.setQueryData(
        ['twin', scope.userId, scope.businessId, scope.storeId, version ?? 'current'],
        { twin, baseline },
      )
    } catch {
      if (!controller.signal.aborted && currentIdentity.current === captured)
        setRetryError('계산 재시도를 확인하지 못했어요. 다시 확인해 주세요.')
    } finally {
      controller.abort()
      if (currentIdentity.current === captured) setRetrying(false)
    }
  }
  return {
    ...context,
    query,
    data,
    delayed,
    calculationReconciling,
    retrying,
    retryError,
    retryCalculation,
    selectVersion,
    viewLatestVersion,
    /**
     * 특정 버전에 고정돼 있는가. 고정돼 있지 않으면 `undefined` 다.
     *
     * **최신 번호는 알려주지 않는다.** 고정된 동안 `twins/current` 를 부르지 않는 것이
     * 이 기능의 계약이다 — 분석 결과는 그 버전 그대로 읽혀야 한다
     * (`twin.test.tsx` 의 "keeps the completed version in memory..." 가 이것을 단정한다).
     * 최신 번호를 보여주려고 그 요청을 넣으면 동결된 화면이 흔들린다.
     */
    pinnedVersion: version,
    loading: context.pending || (!!scope && query.isPending),
    error: context.businesses.error || query.error,
    simulationReady:
      !!data &&
      !query.isFetching &&
      data.twin.simulationReady === true &&
      data.baseline.simulationReady === true &&
      (!(data.twin.estimationProvenance || data.baseline.estimationProvenance) ||
        (data.twin.calculation?.status === 'SUCCEEDED' &&
          data.baseline.calculation?.status === 'SUCCEEDED')),
    refresh: () => {
      setPollEpoch((n) => n + 1)
      if (context.businesses.error) void context.businesses.refetch()
      else void query.refetch()
    },
  }
}
