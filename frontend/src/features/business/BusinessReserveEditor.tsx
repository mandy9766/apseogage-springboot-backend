import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, apiFetchResponse } from '@/shared/api'
import { useSession } from '@/features/auth'
import { DS } from '@/shared/lib/prototype-runtime'
import type { BusinessResponse } from './api'
import { businessQueryKeys, parseReserveAmount, useSelectedBusiness } from './useBusiness'

interface Props {
  businessId: string
  onCancel: () => void
  onSaved: () => void
}

/** BIZ-02의 편집 기준 버전을 BIZ-03에 그대로 전달한다. 금액을 낙관적으로 표시하지 않는다. */
export function BusinessReserveEditor({ businessId, onCancel, onSaved }: Props) {
  const userId = useSession(state => state.user?.userId)
  const client = useQueryClient()
  const [draft, setDraft] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)
  const [needsRefresh, setNeedsRefresh] = useState(false)
  const mounted = useRef(false)
  const request = useRef<AbortController | null>(null)
  const currentScope = () => mounted.current
    && useSession.getState().user?.userId === userId
    && useSelectedBusiness.getState().businessId === businessId

  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false; request.current?.abort() }
  }, [])

  const version = useQuery({
    queryKey: ['business-reserve-edit', userId, businessId],
    queryFn: async ({ signal }) => {
      const response = await apiFetchResponse<BusinessResponse>(`/businesses/${encodeURIComponent(businessId)}`, { signal })
      if (response.data.businessId !== businessId) throw new Error('INVALID_BUSINESS_RESPONSE')
      return { business: response.data, etag: response.headers.get('ETag') }
    },
    enabled: !!userId,
    staleTime: 0,
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
  })
  const value = draft ?? (version.data ? String(version.data.business.minimumReserveAmount) : '')
  const amount = parseReserveAmount(value)
  const canSave = amount !== null && !!version.data?.etag && !version.isFetching
    && !version.isError && !saving && !needsRefresh

  async function reload() {
    setFailure(null)
    const result = await version.refetch()
    if (currentScope() && result.isSuccess) setNeedsRefresh(false)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!canSave || request.current || !currentScope()) return
    const controller = new AbortController()
    request.current = controller
    setSaving(true)
    setFailure(null)
    try {
      const response = await apiFetchResponse<BusinessResponse>(`/businesses/${encodeURIComponent(businessId)}`, {
        method: 'PATCH',
        headers: { 'If-Match': version.data!.etag! },
        body: JSON.stringify({ minimumReserveAmount: amount }),
        signal: controller.signal,
      })
      if (!currentScope()) return
      if (response.data.businessId !== businessId || !Number.isSafeInteger(response.data.minimumReserveAmount)
        || response.data.minimumReserveAmount < 0) throw new Error('INVALID_BUSINESS_RESPONSE')
      client.setQueryData(businessQueryKeys.detail(userId ?? null, businessId), response.data)
      onSaved()
    } catch (error) {
      if (!currentScope() || controller.signal.aborted) return
      if (error instanceof ApiError && error.body.code === 'VERSION_CONFLICT') {
        setNeedsRefresh(true)
        setFailure('다른 변경이 있어 저장하지 못했어요. 최신 잔액을 다시 조회한 뒤 입력한 금액으로 저장해 주세요.')
      } else {
        setFailure('잔액을 저장하지 못했어요. 입력한 금액을 확인하고 다시 시도해 주세요.')
      }
    } finally {
      request.current = null
      if (mounted.current) setSaving(false)
    }
  }

  const Button = DS.Button
  return <form onSubmit={submit} aria-label="최소 유지 잔액 변경" style={{ display: 'flex', flexDirection: 'column', gap: 10, padding: '4px 2px 15px' }}>
    <label style={{ display: 'flex', flexDirection: 'column', gap: 6, font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)' }}>
      최소 유지 잔액(원)
      <input aria-label="최소 유지 잔액(원)" inputMode="numeric" value={value} disabled={saving || version.isPending}
        onChange={event => setDraft(event.target.value)}
        style={{ width: '100%', boxSizing: 'border-box', padding: '10px 12px', border: '1px solid var(--line-strong)', background: 'var(--white)', font: 'var(--fw-regular) var(--fs-sm)/1.5 var(--font-ui)' }} />
    </label>
    {version.isPending ? <span role="status">현재 잔액을 확인하고 있어요.</span> : null}
    {version.isError || (version.isSuccess && !version.data.etag) ? <span role="alert">편집 기준을 불러오지 못했어요. 다시 조회해 주세요.</span> : null}
    {failure ? <span role="alert" style={{ color: 'var(--brand)', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)' }}>{failure}</span> : null}
    <span style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
      <Button variant="primary" size="sm" disabled={!canSave} onClick={submit} aria-label="잔액 저장">{saving ? '저장 중…' : '저장'}</Button>
      <Button variant="secondary" size="sm" disabled={saving} onClick={onCancel} aria-label="잔액 변경 취소">취소</Button>
      {needsRefresh || version.isError || (version.isSuccess && !version.data.etag) ? <Button variant="secondary" size="sm" disabled={version.isFetching || saving} onClick={reload}>최신 잔액 다시 조회</Button> : null}
    </span>
    <span style={{ color: 'var(--text-muted)', font: 'var(--fw-regular) 11px/1.6 var(--font-ui)' }}>원 단위로 입력해 주세요. 변경한 기준은 다음 시뮬레이션과 재평가부터 반영돼요.</span>
  </form>
}
