import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { PrototypeV7App } from './PrototypeV7App'
import { LiveScenarioEditor } from '@/features/scenario-draft/LiveScenarioEditor'
import { twinApi } from '@/features/twin/api'
import { useSession } from '@/features/auth'

const twinState = vi.hoisted(() => ({ current: {} as Record<string, unknown> }))

const dismiss = () => {}
vi.mock('@/features/scenario-draft/useLiveScenario', () => ({
  useLiveScenario: () => ({
    draft: { scenarioId: 'saved', scenarioVersion: 1, name: '이전 계획', twinVersion: 3, cards: [] },
    loading: false,
    // 편집기가 단계를 옮길 때마다 부른다. 실제 훅과 같이 참조가 안정적이어야 효과가 매 렌더 돌지 않는다.
    dismiss,
  }),
}))

vi.mock('@/features/twin/useTwin', () => ({
  useTwin: () => twinState.current,
}))
vi.mock('@/features/simulation-history', () => ({
  PrototypeHistory: ({ onNew }: { onNew?: () => void }) =>
    <button disabled={!onNew} onClick={onNew}>새 시뮬레이션 만들기</button>,
}))
beforeEach(() => {
  window.scrollTo = vi.fn()
  twinState.current = { simulationReady: false, loading: true, scope: undefined }
})
afterEach(() => { cleanup(); useSession.getState().clear(); vi.unstubAllGlobals(); window.history.replaceState(null, '', '/') })

it('keeps restored drafts while allowing the guide to open card selection before preparation', async () => {
  const onGo = vi.fn()
  render(<QueryClientProvider client={new QueryClient()}>
    <LiveScenarioEditor view="sim-intro" onGo={onGo}
      scope={{ userId: 'u', businessId: 'b', storeId: 's' }}
      twinVersion={3} months={[]} simulationReady={false} />
  </QueryClientProvider>)
  expect(screen.getByText('이전 계획 · 저장된 초안')).toHaveClass('prototype-sr-only')
  await userEvent.click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
  expect(onGo).toHaveBeenCalledWith('sim-pick')
  expect(screen.queryByText('분석 자료를 확인하고 있어요.')).not.toBeInTheDocument()
})

it.each([
  ['dash-plan', '다른 계획 만들기'],
  ['saved', '새 시뮬레이션 만들기'],
  ['sim-empty', '시뮬레이션 돌려보기'],
])('allows %s entry while readiness is unresolved and displays preparation', async (route, label) => {
  window.history.replaceState(null, '', `/#${route}`)
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <PrototypeV7App />
  </QueryClientProvider>)
  const button = screen.getByRole('button', { name: label })
  expect(button).toBeEnabled()
  await userEvent.setup().click(button)
  expect(window.location.hash).toBe('#sim-intro')
  expect(screen.getByText('분석 자료를 확인하고 있어요.')).toBeVisible()
  expect(screen.queryByRole('button', { name: '계획 시작' })).not.toBeInTheDocument()
})

// Spec 2026-09-25-result-analysis-latest-saved F-4
it('결과 분석 메뉴는 남은 결과 주소를 지우고 샘플 없이 결과 화면으로 간다', async () => {
  window.history.replaceState(null, '', '/?resultId=res_01JAV8Q3M7XKPZ9WY2RTBCDEFG#saved')
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <PrototypeV7App />
  </QueryClientProvider>)
  await userEvent.setup().click(screen.getByRole('button', { name: '결과 분석' }))
  expect(window.location.hash).toBe('#sim-result')
  expect(window.location.search).toBe('')
  // 로그인 전이라 최근 저장 결과를 찾지 못한다 — 샘플로 대신하지 않는다
  expect(await screen.findByText('로그인한 뒤 확인해 주세요.')).toBeVisible()
  expect(screen.queryByText(/화면 확인용 예시/)).not.toBeInTheDocument()
})

it('opens the ready simulation route without extra assumption controls', async () => {
  const save = vi.spyOn(twinApi, 'saveAssumptions')
  twinState.current = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: {
      twin: { twinVersion: 3, baseDate: '2026-09-16' },
      baseline: {
        twinVersion: 3,
        minimumReserveAmount: 3000,
        monthly: [],
        estimationProvenance: {
          inputVersion: 3,
          origin: 'SYSTEM_ESTIMATED',
          scheduleMode: 'SOURCE_DOCUMENTED',
          evidence: [],
        },
        forecastBasis: { dataProvenance: { testDataBased: true, kinds: ['TEST_FIXTURE'], datasets: [] } },
      },
    },
    simulationReady: true,
    loading: false,
    selectVersion: vi.fn(),
  }
  window.history.replaceState(null, '', '/#sim-intro')
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const route = () => <QueryClientProvider client={client}>
    <PrototypeV7App />
  </QueryClientProvider>
  const view = render(route())

  expect(screen.getByRole('button', { name: /시뮬레이션 시작하기/ })).toBeEnabled()
  expect(screen.queryByRole('button', { name: '예상 근거·가정 수정' })).not.toBeInTheDocument()
  expect(screen.queryByText('계산 기준')).not.toBeInTheDocument()
  twinState.current = {
    ...twinState.current,
    scope: { userId: 'u', businessId: 'other', storeId: 'other-store' },
    data: {
      ...twinState.current.data as object,
      twin: { twinVersion: 4, baseDate: '2026-09-16' },
    },
  }
  view.rerender(route())
  expect(screen.queryByRole('dialog', { name: '기본 예상 가정 확인' })).not.toBeInTheDocument()
  await userEvent.setup().click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
  expect(window.location.hash).toBe('#sim-pick')
  expect(save).not.toHaveBeenCalled()
  save.mockRestore()
})

it('keeps ready user-confirmed simulation free of extra assumption controls', async () => {
  twinState.current = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: {
      twin: { twinVersion: 4, baseDate: '2026-09-16', assumptions: {} },
      baseline: { twinVersion: 4, minimumReserveAmount: 3000, monthly: [] },
    },
    simulationReady: true,
    loading: false,
    selectVersion: vi.fn(),
  }
  window.history.replaceState(null, '', '/#sim-intro')
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <PrototypeV7App />
  </QueryClientProvider>)
  expect(screen.queryByRole('button', { name: '예상 근거·가정 수정' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: /시뮬레이션 시작하기/ })).toBeEnabled()
})

it('shows Twin load errors and retry on the actual simulation route', async () => {
  const refresh = vi.fn()
  twinState.current = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: undefined,
    simulationReady: false,
    loading: false,
    error: new Error('network'),
    refresh,
  }
  window.history.replaceState(null, '', '/#sim-intro')
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <PrototypeV7App />
  </QueryClientProvider>)
  expect(screen.getByRole('alert')).toHaveTextContent('분석 자료를 불러오지 못했어요')
  await userEvent.setup().click(screen.getByRole('button', { name: '다시 불러오기' }))
  expect(refresh).toHaveBeenCalledOnce()
  expect(screen.queryByRole('button', { name: '예상 근거·가정 수정' })).not.toBeInTheDocument()
  await userEvent.setup().click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
  expect(window.location.hash).toBe('#sim-pick')
})

it('keeps selected cards and entered amounts when automatic preparation becomes ready', async () => {
  useSession.getState().signIn({ accessToken: 'test', refreshToken: 'test', user: { userId: 'u', nickname: '사장', email: null } }, false)
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    if (String(input).includes('/card-presets')) return Response.json({
      content: [{
        presetId: 'preset_hire', actionType: 'HIRE_EMPLOYEE', title: '서버 직원 채용', icon: 'users', category: 'STAFF', kind: 'DECISION',
        directInputSchema: { effectType: 'RECURRING_EXPENSE', valueUnit: 'KRW', amountBasis: 'MONTHLY', direction: 'INCREASE', rateBasis: null, required: true, min: 0, max: 1000000000, defaultValue: null },
        effectSchemas: [{ effectRole: 'DIRECT', effectType: 'RECURRING_EXPENSE', required: true, valueModes: ['DIRECT'], valueUnit: 'KRW', rateBasis: null }],
        scheduleSchema: { modes: ['USER_SELECTED', 'AUTO_PLACED'], monthFormat: 'YYYY-MM', nonContiguousAllowed: true, runDurationMonths: { min: 1, max: 12 } },
        relatedPresetIds: [], conflictPresetIds: [],
      }], page: { number: 0, size: 100, totalElements: 1, totalPages: 1 },
    })
    return Response.json({})
  }))
  twinState.current = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: { twin: { twinVersion: 3 }, baseline: { twinVersion: 3, monthly: [] } },
    simulationReady: false, loading: false,
  }
  window.history.replaceState(null, '', '/#sim-pick')
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const route = () => <QueryClientProvider client={client}><PrototypeV7App /></QueryClientProvider>
  const view = render(route())
  await screen.findByText('서버 직원 채용')
  await userEvent.click(screen.getByTitle('금액 고치기'))
  await userEvent.type(screen.getByRole('textbox', { name: '서버 직원 채용 금액 (만원)' }), '250{Enter}')
  await userEvent.click(screen.getByRole('button', { name: '담기' }))
  expect(screen.getByRole('button', { name: /1장으로 시작/ })).toBeEnabled()

  twinState.current = { ...twinState.current, simulationReady: true }
  view.rerender(route())
  await screen.findAllByText('서버 직원 채용')
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('250')
  expect(screen.getByRole('button', { name: /1장으로 시작/ })).toBeEnabled()
})
