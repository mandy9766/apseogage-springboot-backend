import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, render, renderHook, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { ReactNode } from 'react'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import '@/entities/prototype-data'
import '@/pages'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

const alert = {
  alertId: 'alt_real',
  type: 'SCENARIO_RISK_CHANGED',
  severity: 'WARNING',
  title: '활성 계획의 잔액 감소',
  body: '최저 월말 잔액이 줄었어요.',
  previousValue: { label: '이전 최저 월말 잔액', amount: 5000000 },
  currentValue: { label: '현재 최저 월말 잔액', amount: 3000000 },
  changeRate: -0.4,
  causeEventIds: [],
  relatedRef: { type: 'SIMULATION_RESULT', id: 'res_real', available: null },
  dedupKey: 'one',
  read: false,
  createdAt: '2026-09-15T03:00:00Z',
}
const page = (content = [alert], unreadCount = content.length) => ({
  content,
  unreadCount,
  page: { number: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0 },
})
const preferences = {
  autoReevaluationEnabled: false,
  inAppAlertEnabled: false,
  pushEnabled: false,
  thresholds: {
    salesDropWarning: -0.15,
    salesDropCritical: null,
    materialCostRatioRiseWarning: 0.03,
    settlementDelayDaysWarning: 1,
    recurringCostRiseWarning: 0.05,
    scenarioCashDropWarning: -0.3,
    cooldownMinutes: 1440,
  },
  updatedAt: null,
}
const detail = {
  ...alert,
  detector: null,
  evidence: [],
  twinVersion: 8,
  changes: [
    { metric: 'VERDICT', before: 'SAFE', after: 'RESERVE_BREACH', unit: 'VERDICT' },
    { metric: 'MINIMUM_MONTH_END_BALANCE', before: 5000000, after: 3000000, unit: 'KRW' },
    { metric: 'CASH_GAP', before: null, after: null, unit: 'MONTH' },
  ],
  appliedRule: {
    version: 'notification-default-v1',
    conditions: [
      {
        metric: 'MINIMUM_MONTH_END_BALANCE',
        operator: 'RELATIVE_DROP_AT_LEAST',
        value: 0.3,
        unit: 'RATIO',
      },
    ],
  },
}
let client: QueryClient
function wrapper({ children }: { children: ReactNode }) {
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}
function signIn(userId = 'usr_a') {
  useSession.getState().signIn(
    {
      accessToken: 'test-token',
      refreshToken: 'test-refresh',
      user: { userId, nickname: '사장', email: null },
    },
    false,
  )
}
function responseFailure() {
  return Response.json(
    { code: 'SERVICE_UNAVAILABLE', message: '알림 서비스에 연결하지 못했어요.' },
    { status: 503 },
  )
}
beforeEach(() => {
  client = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  signIn()
  useSelectedBusiness.getState().select('biz_a')
})
afterEach(() => {
  cleanup()
  client.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
})

it('actual diagnosis does not substitute sample anomalies while loading or after an empty response', async () => {
  let finish!: (value: Response) => void
  vi.stubGlobal(
    'fetch',
    vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          finish = resolve
        }),
    ),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  expect(screen.queryByText('월요일 매출이 평소보다 33만원 적어요')).not.toBeInTheDocument()
  expect(screen.getByText('알림을 불러오는 중이에요.')).toBeInTheDocument()
  await act(async () => {
    finish(Response.json(page([])))
  })
  expect(await screen.findByText('해당하는 알림이 없어요.')).toBeInTheDocument()
})

it('actual diagnosis shows a request error and explicit retry instead of LF_DATA', async () => {
  let failed = true
  vi.stubGlobal(
    'fetch',
    vi.fn(() => Promise.resolve(failed ? responseFailure() : Response.json(page()))),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  expect(await screen.findByRole('alert')).toHaveTextContent('알림')
  failed = false
  await act(async () => {
    screen.getByRole('button', { name: '다시 시도' }).click()
  })
  expect(await screen.findByText(alert.title)).toBeInTheDocument()
})

it('opens the clicked actual detail and displays source values without manufactured statistics or target navigation', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH')
        return Promise.resolve(
          Response.json({ alertId: alert.alertId, read: true, unreadCount: 0 }),
        )
      return Promise.resolve(Response.json(path.includes('/alerts/alt_real') ? detail : page()))
    }),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  const open = await screen.findByRole('button', { name: alert.title })
  await act(async () => {
    open.click()
  })
  expect(await screen.findByText('안전 → 목표 잔액 미달')).toBeInTheDocument()
  expect(screen.getByText('5,000,000원 → 3,000,000원')).toBeInTheDocument()
  expect(screen.getByText(/관련 결과 상세 연결을 준비하고 있어요/)).toBeInTheDocument()
  expect(screen.getByText(/30% 이상 감소/)).toBeInTheDocument()
  expect(screen.queryByText(/3주 연속|12주 평균|84만원/)).not.toBeInTheDocument()
})

export { alert, page, preferences, detail, wrapper, signIn, responseFailure }

it('read failure preserves unread rows and count and does not retry mutations', async () => {
  const { useAlerts } = await import('../useAlerts')
  const writes: RequestInit[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((_path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') {
        writes.push(init)
        return Promise.resolve(responseFailure())
      }
      return Promise.resolve(Response.json(page()))
    }),
  )
  const { result } = renderHook(() => useAlerts(), { wrapper })
  await waitFor(() => expect(result.current.list.data?.unreadCount).toBe(1))
  await act(async () => {
    await result.current.markRead.mutateAsync('alt_real').catch(() => undefined)
  })
  expect(result.current.list.data?.content[0]?.read).toBe(false)
  expect(result.current.list.data?.unreadCount).toBe(1)
  expect(writes).toHaveLength(1)
  expect(JSON.parse(writes[0]!.body as string)).toEqual({ read: true })
})

it('same-user business switch aborts the old query and ignores a late old response', async () => {
  const { useAlerts } = await import('../useAlerts')
  let finish!: (value: Response) => void
  let oldSignal: AbortSignal | undefined | null
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (path.includes('/biz_a/')) {
        oldSignal = init?.signal
        return new Promise<Response>((resolve) => {
          finish = resolve
        })
      }
      return Promise.resolve(Response.json(page([])))
    }),
  )
  const { result } = renderHook(() => useAlerts(), { wrapper })
  await act(async () => {
    useSelectedBusiness.getState().select('biz_b')
  })
  await waitFor(() => expect(result.current.list.data?.content).toEqual([]))
  expect(oldSignal?.aborted).toBe(true)
  await act(async () => {
    finish(Response.json(page()))
  })
  expect(result.current.list.data?.unreadCount).toBe(0)
})

it('another user never receives cached alerts for the same business', async () => {
  const { useAlerts } = await import('../useAlerts')
  vi.stubGlobal(
    'fetch',
    vi.fn(() =>
      Promise.resolve(
        Response.json(useSession.getState().user?.userId === 'usr_a' ? page() : page([])),
      ),
    ),
  )
  const { result } = renderHook(() => useAlerts(), { wrapper })
  await waitFor(() => expect(result.current.list.data?.unreadCount).toBe(1))
  await act(async () => {
    signIn('usr_b')
  })
  expect(result.current.list.data?.content).not.toEqual([alert])
  expect(useSelectedBusiness.getState().businessId).toBeNull()
  // Re-establish the business only after the new account's membership has been checked.
  act(() => useSelectedBusiness.getState().select('biz_a'))
  await waitFor(() => expect(result.current.list.data?.unreadCount).toBe(0))
})

it('settings read never creates consent and failed save keeps the server settings', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  const writes: RequestInit[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((_path: string, init?: RequestInit) => {
      if (init?.method === 'PUT') {
        writes.push(init)
        return Promise.resolve(responseFailure())
      }
      return Promise.resolve(Response.json(preferences))
    }),
  )
  const { result } = renderHook(() => useAlertPreferences(), { wrapper })
  await waitFor(() => expect(result.current.query.data?.updatedAt).toBeNull())
  expect(writes).toHaveLength(0)
  await act(async () => {
    await result.current.save
      .mutateAsync({ autoReevaluationEnabled: true, inAppAlertEnabled: false })
      .catch(() => undefined)
  })
  expect(result.current.query.data?.autoReevaluationEnabled).toBe(false)
  expect(writes).toHaveLength(1)
  expect(JSON.parse(writes[0]!.body as string)).toEqual({
    autoReevaluationEnabled: true,
    inAppAlertEnabled: false,
    pushEnabled: false,
  })
})

it('settings save uses actual response and scope change aborts a pending save', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  let finish!: (value: Response) => void
  let saveSignal: AbortSignal | null | undefined
  vi.stubGlobal(
    'fetch',
    vi.fn((_path: string, init?: RequestInit) => {
      if (init?.method === 'PUT') {
        saveSignal = init.signal
        return new Promise<Response>((resolve) => {
          finish = resolve
        })
      }
      return Promise.resolve(Response.json(preferences))
    }),
  )
  const { result } = renderHook(() => useAlertPreferences(), { wrapper })
  await waitFor(() => expect(result.current.query.isSuccess).toBe(true))
  let pending!: Promise<unknown>
  act(() => {
    pending = result.current.save
      .mutateAsync({ autoReevaluationEnabled: true, inAppAlertEnabled: true })
      .catch(() => undefined)
  })
  await waitFor(() => expect(saveSignal).toBeDefined())
  await act(async () => {
    useSelectedBusiness.getState().select('biz_b')
  })
  expect(saveSignal?.aborted).toBe(true)
  await act(async () => {
    finish(
      Response.json({
        ...preferences,
        autoReevaluationEnabled: true,
        inAppAlertEnabled: true,
        updatedAt: '2026-09-15T04:00:00Z',
        appliedFrom: 'NEXT_DETECTION',
      }),
    )
    await pending
  })
  await waitFor(() => expect(result.current.query.data?.autoReevaluationEnabled).toBe(false))
})

it('uses one public API prefix and the approved importance filter at the fetch boundary', async () => {
  const { useAlerts } = await import('../useAlerts')
  const paths: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string) => {
      paths.push(path)
      return Promise.resolve(Response.json(page()))
    }),
  )
  const { result } = renderHook(() => useAlerts({ severity: 'WARNING,CRITICAL', read: false }), {
    wrapper,
  })
  await waitFor(() => expect(result.current.list.isSuccess).toBe(true))
  expect(paths).toEqual([
    '/api/v1/businesses/biz_a/alerts?page=0&size=20&sort=createdAt%2Cdesc&read=false&severity=WARNING%2CCRITICAL',
  ])
})

it('all-read shares the server unread count across list observers', async () => {
  const { useAlerts } = await import('../useAlerts')
  let isRead = false
  const writes: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'POST') {
        writes.push(path)
        isRead = true
        return Promise.resolve(Response.json({ updatedCount: 1, unreadCount: 0 }))
      }
      return Promise.resolve(Response.json(page([{ ...alert, read: isRead }], isRead ? 0 : 1)))
    }),
  )
  const { result } = renderHook(
    () => ({ one: useAlerts(), two: useAlerts({ severity: 'WARNING,CRITICAL' }) }),
    { wrapper },
  )
  await waitFor(() => expect(result.current.two.list.isSuccess).toBe(true))
  await act(async () => {
    await result.current.one.markAll.mutateAsync()
  })
  await waitFor(() => expect(result.current.two.list.data?.unreadCount).toBe(0))
  expect(result.current.one.list.data?.content[0]?.read).toBe(true)
  expect(writes).toEqual(['/api/v1/businesses/biz_a/alerts/read-all'])
})

it('does not fetch preferences or create consent before a business is selected', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  useSelectedBusiness.getState().clear()
  const calls: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string) => {
      calls.push(path)
      return Promise.resolve(Response.json(preferences))
    }),
  )
  const { result } = renderHook(() => useAlertPreferences(), { wrapper })
  expect(result.current.enabled).toBe(false)
  expect(calls).toEqual([])
})

it('MyPage enables in-app delivery and lets users choose types without channel controls', async () => {
  let saved = { ...preferences, typeSettings: { SCENARIO_RISK_CHANGED: true, SALES_DROP: true } }
  let fail = false
  const writes: unknown[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (path.endsWith('/notification-preferences')) {
        if (init?.method === 'PUT') {
          const input = JSON.parse(init.body as string)
          writes.push(input)
          if (fail) return Promise.resolve(responseFailure())
          saved = { ...saved, ...input }
          return Promise.resolve(Response.json({ ...saved, appliedFrom: 'NEXT_DETECTION' }))
        }
        return Promise.resolve(Response.json(saved))
      }
      if (path.includes('/auth/identities'))
        return Promise.resolve(Response.json({ identities: [], identityVerified: false }))
      if (/\/businesses\/biz_a$/.test(path))
        return Promise.resolve(
          Response.json({
            businessId: 'biz_a',
            name: '실제 가게',
            industry: 'CAFE',
            minimumReserveAmount: 3000000,
          }),
        )
      return Promise.resolve(
        Response.json({
          content: [
            { businessId: 'biz_a', name: '실제 가게', role: 'OWNER', primaryStoreId: null },
          ],
          page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
        }),
      )
    }),
  )
  const MyPage = prototypeWindow.MyPage
  render(<MyPage />, { wrapper })
  await screen.findByRole('group', { name: '지금 보고 있는 가게' })
  expect(writes).toEqual([])
  await act(async () => {
    screen.getByRole('button', { name: '알림' }).click()
  })
  await waitFor(() => expect(screen.getByRole('switch', { name: '계획의 위험이 커졌을 때' })).toBeEnabled())
  for (const name of ['앱 알림', '모바일 Push', '카카오 알림톡', '이메일']) {
    expect(screen.queryByRole('switch', { name })).not.toBeInTheDocument()
  }
  expect(screen.queryByText('어떻게 받을까요')).not.toBeInTheDocument()
  expect(screen.getByRole('switch', { name: '활성 계획 재평가 알림' })).toHaveAttribute(
    'aria-checked',
    'false',
  )
  expect(writes).toEqual([
    { autoReevaluationEnabled: false, inAppAlertEnabled: true, pushEnabled: false },
  ])
  await act(async () => {
    screen.getByRole('switch', { name: '계획의 위험이 커졌을 때' }).click()
  })
  await waitFor(() => expect(screen.getByRole('switch', { name: '계획의 위험이 커졌을 때' })).toHaveAttribute('aria-checked', 'false'))
  expect(writes[1]).toEqual({ autoReevaluationEnabled: false, inAppAlertEnabled: true, pushEnabled: false, typeSettings: { SCENARIO_RISK_CHANGED: false } })
  expect(screen.queryByText('같은 알림 다시 안 보내기')).not.toBeInTheDocument()
  fail = true
  await act(async () => {
    screen.getByRole('switch', { name: '활성 계획 재평가 알림' }).click()
  })
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('저장하지 못했어요'))
  expect(screen.getByRole('switch', { name: '활성 계획 재평가 알림' })).toHaveAttribute(
    'aria-checked',
    'false',
  )
})

it('in-app activation waits for success, stops on failure and retries without changing type choices', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  const saved = { ...preferences, typeSettings: { SALES_DROP: false } }
  let fail = true
  const writes: unknown[] = []
  vi.stubGlobal('fetch', vi.fn((_path: string, init?: RequestInit) => {
    if (init?.method !== 'PUT') return Promise.resolve(Response.json(saved))
    const input = JSON.parse(init.body as string)
    writes.push(input)
    return Promise.resolve(fail ? responseFailure() : Response.json({ ...saved, ...input, appliedFrom: 'NEXT_DETECTION' }))
  }))
  const { result } = renderHook(() => useAlertPreferences({ alwaysEnableInApp: true }), { wrapper })
  await waitFor(() => expect(result.current.save.isError).toBe(true))
  expect(result.current.inAppReady).toBe(false)
  expect(result.current.query.data?.inAppAlertEnabled).toBe(false)
  await act(async () => { await result.current.query.refetch() })
  expect(writes).toHaveLength(1)
  fail = false
  act(() => result.current.activateInApp())
  await waitFor(() => expect(result.current.inAppReady).toBe(true))
  expect(result.current.query.data?.typeSettings).toEqual({ SALES_DROP: false })
  expect(writes).toEqual([
    { autoReevaluationEnabled: false, inAppAlertEnabled: true, pushEnabled: false },
    { autoReevaluationEnabled: false, inAppAlertEnabled: true, pushEnabled: false },
  ])
})

it('already enabled in-app delivery does not write preferences on entry', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  const writes: unknown[] = []
  vi.stubGlobal('fetch', vi.fn((_path: string, init?: RequestInit) => {
    if (init?.method === 'PUT') writes.push(init.body)
    return Promise.resolve(Response.json({ ...preferences, inAppAlertEnabled: true }))
  }))
  const { result } = renderHook(() => useAlertPreferences({ alwaysEnableInApp: true }), { wrapper })
  await waitFor(() => expect(result.current.inAppReady).toBe(true))
  expect(writes).toEqual([])
})

it('activation does not run without a business or a successful settings response', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  useSelectedBusiness.getState().clear()
  const methods: string[] = []
  vi.stubGlobal('fetch', vi.fn((_path: string, init?: RequestInit) => {
    methods.push(init?.method ?? 'GET')
    return Promise.resolve(responseFailure())
  }))
  const { result } = renderHook(() => useAlertPreferences({ alwaysEnableInApp: true }), { wrapper })
  expect(methods).toEqual([])
  act(() => useSelectedBusiness.getState().select('biz_a'))
  await waitFor(() => expect(result.current.query.isError).toBe(true))
  expect(methods).toEqual(['GET'])
  expect(result.current.inAppReady).toBe(false)
})

it('activation refuses a success body that still reports in-app delivery off', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(preferences))))
  const { result } = renderHook(() => useAlertPreferences({ alwaysEnableInApp: true }), { wrapper })
  await waitFor(() => expect(result.current.save.isError).toBe(true))
  expect(result.current.inAppReady).toBe(false)
  expect(result.current.query.data?.inAppAlertEnabled).toBe(false)
})

it('a late in-app activation response cannot overwrite another business preferences', async () => {
  const { useAlertPreferences } = await import('../useAlerts')
  let finish!: (response: Response) => void
  let signal: AbortSignal | null | undefined
  const writes: string[] = []
  vi.stubGlobal('fetch', vi.fn((path: string, init?: RequestInit) => {
    if (init?.method === 'PUT') {
      writes.push(path)
      signal = init.signal
      return new Promise<Response>((resolve) => { finish = resolve })
    }
    return Promise.resolve(Response.json({ ...preferences, inAppAlertEnabled: path.includes('biz_b'), autoReevaluationEnabled: path.includes('biz_b') }))
  }))
  const { result } = renderHook(() => useAlertPreferences({ alwaysEnableInApp: true }), { wrapper })
  await waitFor(() => expect(writes).toHaveLength(1))
  act(() => useSelectedBusiness.getState().select('biz_b'))
  await waitFor(() => expect(result.current.inAppReady).toBe(true))
  expect(signal?.aborted).toBe(true)
  await act(async () => {
    finish(Response.json({ ...preferences, inAppAlertEnabled: true, appliedFrom: 'NEXT_DETECTION' }))
  })
  expect(result.current.query.data?.autoReevaluationEnabled).toBe(true)
  expect(writes).toEqual(['/api/v1/businesses/biz_a/notification-preferences'])
  act(() => useSelectedBusiness.getState().select('biz_a'))
  await waitFor(() => expect(writes).toHaveLength(2))
  await act(async () => {
    finish(Response.json({ ...preferences, inAppAlertEnabled: true, appliedFrom: 'NEXT_DETECTION' }))
  })
  await waitFor(() => expect(result.current.inAppReady).toBe(true))
})

it('a bell read failure remains visible in the diagnosis observer', async () => {
  const { useAlerts } = await import('../useAlerts')
  vi.stubGlobal(
    'fetch',
    vi.fn((_path: string, init?: RequestInit) =>
      Promise.resolve(init?.method === 'PATCH' ? responseFailure() : Response.json(page())),
    ),
  )
  const { result } = renderHook(() => ({ bell: useAlerts(), diagnosis: useAlerts() }), { wrapper })
  await waitFor(() => expect(result.current.bell.list.isSuccess).toBe(true))
  await act(async () => {
    await result.current.bell.markRead.mutateAsync('alt_real').catch(() => undefined)
  })
  await waitFor(() => expect(result.current.diagnosis.readError).toBe(true))
})

it('missing detail remains an error rather than a demo or unrelated target', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH')
        return Promise.resolve(
          Response.json({ alertId: alert.alertId, read: true, unreadCount: 0 }),
        )
      return Promise.resolve(
        path.endsWith('/alt_real')
          ? Response.json(
              { code: 'ALERT_NOT_FOUND', message: '알림을 찾을 수 없습니다.' },
              { status: 404 },
            )
          : Response.json(page()),
      )
    }),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  const open = await screen.findByRole('button', { name: alert.title })
  await act(async () => {
    open.click()
  })
  expect(await screen.findByRole('alert')).toHaveTextContent('불러오지 못했어요')
  expect(screen.queryByText('안전 → 목표 잔액 미달')).not.toBeInTheDocument()
})

it('bell returns to the remaining first page after reading the only item on page two', async () => {
  let rows = Array.from({ length: 21 }, (_, index) => ({
    ...alert,
    alertId: `alt_page_${index}`,
    title: `페이지 알림 ${index + 1}`,
  }))
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') {
        rows = rows.filter((row) => !path.endsWith(`/${row.alertId}`))
        return Promise.resolve(
          Response.json({ alertId: 'alt_page_20', read: true, unreadCount: 20 }),
        )
      }
      const number = Number(new URL(path, 'http://localhost').searchParams.get('page'))
      return Promise.resolve(
        Response.json({
          content: rows.slice(number * 20, (number + 1) * 20),
          unreadCount: rows.length,
          page: {
            number,
            size: 20,
            totalElements: rows.length,
            totalPages: Math.ceil(rows.length / 20),
          },
        }),
      )
    }),
  )
  const Panel = prototypeWindow.AlertPanel
  render(<Panel />, { wrapper })
  await screen.findByText('페이지 알림 1')
  await act(async () => {
    screen.getByRole('button', { name: '다음' }).click()
  })
  await screen.findByText('페이지 알림 21')
  await act(async () => {
    screen.getByTitle('읽음으로 표시').click()
  })
  expect(await screen.findByText('페이지 알림 1')).toBeInTheDocument()
  expect(screen.getAllByTitle('읽음으로 표시')).toHaveLength(20)
  expect(screen.queryByText('페이지 알림 21')).not.toBeInTheDocument()
  expect(screen.queryByText('확인하지 않은 알림이 없어요.')).not.toBeInTheDocument()
})

it('bell settles on page zero without repeat requests when read-all empties page two', async () => {
  let empty = false
  const requestedPages: number[] = []
  const rows = Array.from({ length: 21 }, (_, index) => ({
    ...alert,
    alertId: `alt_page_${index}`,
    title: `페이지 알림 ${index + 1}`,
  }))
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'POST') {
        empty = true
        return Promise.resolve(Response.json({ updatedCount: 21, unreadCount: 0 }))
      }
      const number = Number(new URL(path, 'http://localhost').searchParams.get('page'))
      requestedPages.push(number)
      return Promise.resolve(
        Response.json({
          content: empty ? [] : rows.slice(number * 20, (number + 1) * 20),
          unreadCount: empty ? 0 : 21,
          page: { number, size: 20, totalElements: empty ? 0 : 21, totalPages: empty ? 0 : 2 },
        }),
      )
    }),
  )
  const Panel = prototypeWindow.AlertPanel
  const view = render(<Panel />, { wrapper })
  await screen.findByText('페이지 알림 1')
  await act(async () => {
    screen.getByRole('button', { name: '다음' }).click()
  })
  await screen.findByText('페이지 알림 21')
  await act(async () => {
    screen.getByRole('button', { name: '모두 읽음으로 표시' }).click()
  })
  await waitFor(() => expect(requestedPages).toEqual([0, 1, 1, 0]))
  expect(await screen.findByText('확인하지 않은 알림이 없어요.')).toBeInTheDocument()
  await act(async () => {
    view.rerender(<Panel />)
  })
  expect(requestedPages).toEqual([0, 1, 1, 0])
})

it('diagnosis cards return to a valid page after refreshed result metadata shrinks', async () => {
  let shrunk = false
  const rows = Array.from({ length: 21 }, (_, index) => ({
    ...alert,
    alertId: `alt_page_${index}`,
    title: `페이지 알림 ${index + 1}`,
  }))
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string) => {
      const number = Number(new URL(path, 'http://localhost').searchParams.get('page'))
      const current = shrunk ? rows.slice(0, 20) : rows
      return Promise.resolve(
        Response.json({
          content: current.slice(number * 20, (number + 1) * 20),
          unreadCount: current.length,
          page: {
            number,
            size: 20,
            totalElements: current.length,
            totalPages: Math.ceil(current.length / 20),
          },
        }),
      )
    }),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  await screen.findByRole('button', { name: '페이지 알림 1' })
  await act(async () => {
    screen.getByRole('button', { name: '다음' }).click()
  })
  await screen.findByRole('button', { name: '페이지 알림 21' })
  shrunk = true
  await act(async () => {
    await client.invalidateQueries({ queryKey: ['notifications'] })
  })
  expect(await screen.findByRole('button', { name: '페이지 알림 1' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '페이지 알림 21' })).not.toBeInTheDocument()
})

it('displays anomaly ratios, delay days and detector samples through the existing detail panel', async () => {
  const anomaly = {
    ...detail,
    type: 'MATERIAL_COST_RATIO_SPIKE',
    title: '재료비 비중 상승',
    relatedRef: null,
    detector: {
      name: 'MATERIAL_COST_RATIO_SPIKE',
      version: 'anomaly-1.0',
      sampleCount: 2,
      minimumSamples: 2,
    },
    changes: [
      { metric: 'MATERIAL_COST_RATIO', before: 0.3, after: 0.34, unit: 'RATIO' },
      { metric: 'SETTLEMENT_DELAY_DAYS', before: 0, after: 2, unit: 'DAYS' },
    ],
    appliedRule: {
      version: 'anomaly-1.0',
      conditions: [
        {
          metric: 'MATERIAL_COST_RATIO',
          operator: 'GREATER_THAN_OR_EQUAL',
          value: 0.03,
          unit: 'RATIO',
        },
        { metric: 'EXPENSE_AMOUNT', operator: 'GREATER_THAN_OR_EQUAL', value: 3, unit: 'RATIO' },
        { metric: 'SETTLEMENT_AMOUNT', operator: 'NOT_EQUAL', value: 0, unit: 'KRW' },
      ],
    },
  }
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) =>
      Promise.resolve(
        Response.json(
          init?.method === 'PATCH'
            ? { alertId: alert.alertId, read: true, unreadCount: 0 }
            : path.includes('/alerts/alt_real')
              ? anomaly
              : page(),
        ),
      ),
    ),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  const open = await screen.findByRole('button', { name: alert.title })
  await act(async () => {
    open.click()
  })
  expect(await screen.findByText('+30% → +34%')).toBeInTheDocument()
  expect(screen.getByText('0일 → 2일')).toBeInTheDocument()
  // 비교 기준을 모르는 탐지기는 표본 수만 문장으로 적고, 탐지기 코드·버전은 내지 않는다.
  expect(screen.getByText('평소 값 2번과 비교했어요.')).toBeInTheDocument()
  expect(screen.queryByText(/MATERIAL_COST_RATIO_SPIKE|anomaly-1\.0|표본/)).not.toBeInTheDocument()
  expect(screen.getByText(/이상 \+3%p/)).toBeInTheDocument()
  expect(screen.getByText(/이상 3배/)).toBeInTheDocument()
  expect(screen.getByText(/예정액과 입금액이 다름/)).toBeInTheDocument()
  expect(screen.queryByText('연결된 대상이 없어요.')).not.toBeInTheDocument()
})

it('explains a sales-drop anomaly in plain words without detector codes, ids or missing-value rows', async () => {
  const sales = {
    ...detail,
    alertId: 'alt_real',
    type: 'SALES_DROP',
    title: '매출이 평소보다 줄었어요',
    body: '최근 4주 같은 요일의 동일 POS 채널과 비교했어요.',
    previousValue: { label: '비교 기준', amount: 956750 },
    currentValue: { label: '현재 값', amount: 546000 },
    changeRate: -0.4293,
    causeEventIds: ['cfe_hidden_cause'],
    relatedRef: null,
    twinVersion: 2,
    detector: {
      name: 'SALES_DROP',
      version: 'anomaly-1.0',
      baselineWindow: 'RECENT_4W_SAME_WEEKDAY',
      sampleCount: 4,
      minimumSamples: 3,
    },
    evidence: [
      { label: '비교 기준', amount: 956750 },
      { label: '현재 값', amount: 546000 },
    ],
    changes: [{ metric: 'SALES_AMOUNT', before: 956750, after: 546000, unit: 'KRW' }],
    appliedRule: {
      version: 'anomaly-1.0',
      conditions: [
        { metric: 'SALES_AMOUNT', operator: 'LESS_THAN_OR_EQUAL', value: -0.15, unit: 'RATIO' },
      ],
    },
  }
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) =>
      Promise.resolve(
        Response.json(
          init?.method === 'PATCH'
            ? { alertId: sales.alertId, read: true, unreadCount: 0 }
            : path.includes('/alerts/alt_real')
              ? sales
              : page([sales as unknown as typeof alert]),
        ),
      ),
    ),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  expect(await screen.findByText('새로 확인할 알림이 1건 있어요.')).toBeInTheDocument()
  // 값을 주는 API 가 없는 요약 카드는 "미제공" 으로 두지 않고 숨긴다.
  expect(screen.queryByText(/이어지는 변화|한 번뿐인 일|이번 달 현금 영향/)).not.toBeInTheDocument()
  // 평소와 이번을 막대로 나란히 둔다 — 큰 값이 기준 길이, 줄어든 이번 값은 파란색 (Spec 2026-09-28-demo-summary-and-anomaly-chart 3).
  expect(screen.getByRole('img', { name: '평소 956,750원, 이번 546,000원' })).toBeInTheDocument()
  await waitFor(() => expect(screen.getAllByTestId('compare-bar')[0]).toHaveStyle({ width: '100%' }))
  const [usual, now] = screen.getAllByTestId('compare-bar')
  expect(usual).toHaveStyle({ background: 'var(--ink-300)' })
  expect(now!.style.width).toBe(`${(546000 / 956750) * 100}%`)
  expect(now).toHaveStyle({ background: '#1B62D4' })
  const open = screen.getByRole('button', { name: sales.title })
  await act(async () => {
    open.click()
  })
  expect(await screen.findByText('최근 4주 같은 요일 4번과 비교했어요.')).toBeInTheDocument()
  expect(screen.getByText('알림 기준')).toBeInTheDocument()
  expect(screen.getByText('평소보다 15% 이상 줄면 알려드려요')).toBeInTheDocument()
  // 전후 금액은 변화 줄에 한 번만 적는다.
  expect(screen.getByText('956,750원 → 546,000원')).toBeInTheDocument()
  expect(screen.queryByText(/비교 기준: |현재 값: /)).not.toBeInTheDocument()
  for (const hidden of [
    /SALES_DROP/,
    /anomaly-1\.0/,
    /RECENT_4W_SAME_WEEKDAY/,
    /표본/,
    /데이터 버전/,
    /원인 이벤트/,
    /cfe_hidden_cause/,
    /연결된 대상이 없어요/,
    /미제공/,
    /날짜별 변화와 평소 범위/,
  ])
    expect(screen.queryByText(hidden)).not.toBeInTheDocument()
})

it('hides comparison rows and says there is nothing new when values and unread alerts are absent', async () => {
  const bare = {
    ...alert,
    previousValue: undefined,
    currentValue: undefined,
    changeRate: null,
  } as unknown as typeof alert
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(page([bare], 0)))))
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  expect(await screen.findByText('새로 확인할 알림이 없어요.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: bare.title })).toBeInTheDocument()
  expect(screen.queryByText(/이전과 차이|이전 결과와 비교|미제공/)).not.toBeInTheDocument()
})

it('평소와 다른 점: "중요" 필터 없이 전체만, 줄어든 값은 파란색, 요약 리포트로 돌아가기', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(page()))))
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  const diff = await screen.findByText('-2,000,000원')
  expect(diff).toHaveStyle({ color: '#1B62D4' })
  expect(screen.getByText('-40%')).toHaveStyle({ color: '#1B62D4' })
  expect(screen.queryByRole('button', { name: '중요' })).not.toBeInTheDocument()
  expect(screen.getByText('전체')).toBeInTheDocument()
  screen.getByRole('button', { name: /요약 리포트로 돌아가기/ }).click()
  await waitFor(() => expect(screen.queryByRole('button', { name: /요약 리포트로 돌아가기/ })).not.toBeInTheDocument())
})

it('expanding an alert card does not mark it read — only the explicit button does', async () => {
  const writes: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') {
        writes.push(path)
        return Promise.resolve(Response.json({ alertId: 'alt_real', read: true, unreadCount: 0 }))
      }
      if (/\/alerts\/alt_real(\?|$)/.test(path)) return Promise.resolve(Response.json(detail))
      return Promise.resolve(Response.json(page()))
    }),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  const open = await screen.findByRole('button', { name: alert.title })
  await act(async () => {
    open.click()
  })
  expect(await screen.findByText('안전 → 목표 잔액 미달')).toBeInTheDocument()
  expect(writes).toEqual([])
  expect(screen.getByText(/안 읽음/)).toBeInTheDocument()
  await act(async () => {
    screen.getByRole('button', { name: '읽음으로 표시' }).click()
  })
  await waitFor(() => expect(writes).toEqual(['/api/v1/businesses/biz_a/alerts/alt_real']))
})

it('opening an alert from the bell panel navigates without marking it read', async () => {
  const business = { businessId: 'biz_a', primaryStoreId: 'str_a', name: '싸피식당', role: 'OWNER' }
  const writes: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') {
        writes.push(path)
        return Promise.resolve(Response.json({ alertId: 'alt_real', read: true, unreadCount: 0 }))
      }
      if (/\/businesses(\?|$)/.test(path))
        return Promise.resolve(Response.json({ content: [business] }))
      if (/\/businesses\/biz_a(\?|$)/.test(path)) return Promise.resolve(Response.json(business))
      return Promise.resolve(Response.json(page()))
    }),
  )
  const opened: string[] = []
  const Shell = prototypeWindow.Shell
  render(<Shell onAlerts={(id: string) => opened.push(id)} />, { wrapper })
  const bell = await screen.findByRole('button', { name: /알림/ })
  await act(async () => {
    bell.click()
  })
  const open = await screen.findByRole('button', { name: new RegExp(alert.title) })
  await act(async () => {
    open.click()
  })
  expect(opened).toEqual(['alt_real'])
  expect(writes).toEqual([])
})

it('draws the judged samples as a line — usual level dashed, only this time highlighted (demo 2026-09-28)', async () => {
  const merchant = {
    ...detail,
    alertId: 'alt_line',
    type: 'LARGE_EXPENSE',
    title: '한우리마트 출금이 평소보다 컸어요',
    body: '2026-09-26 · 계좌 출금 · 같은 거래처의 직전 28일 출금 중앙값과 비교했어요.',
    previousValue: { label: '비교 기준', amount: 35000 },
    currentValue: { label: '현재 값', amount: 480000 },
    changeRate: 12.714,
    causeEventIds: [],
    relatedRef: null,
    twinVersion: 3,
    evidence: [
      { label: '비교 기준', amount: 35000 },
      { label: '현재 값', amount: 480000 },
      { label: '평소 2026-09-20', amount: 35000 },
      { label: '평소 2026-09-21', amount: 30000 },
      { label: '평소 2026-09-23', amount: 40000 },
      { label: '이번 2026-09-26', amount: 480000 },
    ],
    changes: [{ metric: 'EXPENSE_AMOUNT', before: 35000, after: 480000, unit: 'KRW' }],
  }
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string) =>
      Promise.resolve(
        Response.json(
          path.includes('/alerts/alt_line') ? merchant : page([merchant as unknown as typeof alert]),
        ),
      ),
    ),
  )
  const Dashboard = prototypeWindow.FirstDashboard
  render(<Dashboard tab="평소와 다른 점" />, { wrapper })
  expect(
    await screen.findByRole('img', { name: '평소 35,000원, 이번 480,000원 (3번의 평소 값과 비교)' }),
  ).toBeInTheDocument()
  expect(screen.getAllByTestId('series-point')).toHaveLength(3)
  expect(screen.getByTestId('series-current')).toHaveAttribute('fill', '#D92D20')
  expect(screen.getByTestId('series-usual')).toHaveAttribute('stroke-dasharray', '4 4')
  expect(screen.getByText('이번 480,000원')).toBeInTheDocument()
  expect(screen.getByText('평소 35,000원')).toBeInTheDocument()
  expect(screen.getByText('9.26')).toBeInTheDocument()
  expect(screen.queryAllByTestId('compare-bar')).toHaveLength(0)
  // 펼친 근거 목록에는 표본 줄을 다시 적지 않는다 — 그래프가 보여 준다.
  await act(async () => {
    screen.getByRole('button', { name: merchant.title }).click()
  })
  expect(await screen.findByText('알림 기준')).toBeInTheDocument()
  expect(screen.queryByText(/(평소|이번) 2026-09-2\d: /)).not.toBeInTheDocument()
})
