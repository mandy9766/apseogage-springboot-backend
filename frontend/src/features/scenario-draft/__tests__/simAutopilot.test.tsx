import { StrictMode, useState } from 'react'
import { act, cleanup, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { useSession } from '@/features/auth'
import { LiveScenarioEditor } from '../LiveScenarioEditor'
import { setChatHandoff, takeChatHandoff } from '../chatHandoff'

// [AI가 이어서 진행] (Spec 2026-09-27-chat-launcher-and-sim-autopilot 3).
// 누르기 전에는 아무것도 저장하지 않고(FR-AI-020), 누르면 카드·기간을 기존 단계 함수로 저장한 뒤
// 유형 단계에서 멈춘다 — 유형·유보 비율은 사장님이 고른다 (BR-046).

const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const months = [
  '2026-10', '2026-11', '2026-12', '2027-01', '2027-02', '2027-03',
  '2027-04', '2027-05', '2027-06', '2027-07', '2027-08', '2027-09',
]
const preset = {
  presetId: 'hire-part-timer',
  actionType: 'HIRE_EMPLOYEE',
  title: '알바 채용',
  icon: 'users',
  category: 'STAFF',
  kind: 'DECISION',
  directInputSchema: {
    effectType: 'RECURRING_EXPENSE',
    valueUnit: 'KRW',
    amountBasis: 'MONTHLY',
    direction: 'INCREASE',
    rateBasis: null,
    required: true,
    min: 0,
    max: 1000000000,
    defaultValue: null,
  },
  effectSchemas: [
    { effectRole: 'DIRECT', effectType: 'RECURRING_EXPENSE', required: true, valueModes: ['DIRECT'], valueUnit: 'KRW', rateBasis: null },
  ],
  scheduleSchema: {
    modes: ['USER_SELECTED', 'AUTO_PLACED'],
    monthFormat: 'YYYY-MM',
    nonContiguousAllowed: true,
    runDurationMonths: { min: 1, max: 12 },
  },
  relatedPresetIds: [],
  conflictPresetIds: [],
}
const handoff = {
  presetId: 'hire-part-timer',
  title: '알바 채용',
  amount: 1_200_000,
  startMonth: '2026-12',
  durationMonths: 10,
}
const MESSAGE_STOPPED = '자동 진행을 멈췄어요. 이 화면에서 이어서 진행해 주세요.'
const MESSAGE_TYPE = '유형과 유보 비율을 골라 주세요. 고르면 이어서 진행해요.'

afterEach(() => {
  cleanup()
  sessionStorage.clear()
  localStorage.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
  takeChatHandoff()
})

function open() {
  useSession.getState().signIn(
    { accessToken: 'a', refreshToken: 'r', user: { userId: 'usr_1', nickname: '사장', email: null } },
    false,
  )
  function Harness() {
    const [view, setView] = useState('sim-pick')
    return (
      <>
        <span data-testid="view">{view}</span>
        <LiveScenarioEditor scope={scope} simulationReady twinVersion={3} months={months} view={view} onGo={setView} />
      </>
    )
  }
  // StrictMode 의 이중 효과에도 단계마다 한 번만 저장하는지 함께 본다.
  return renderPrototype(
    <StrictMode>
      <Harness />
    </StrictMode>,
  )
}

/**
 * 초안이 없는 서버 흉내. 미리보기·조회를 뺀 쓰기 요청을 순서대로 기록한다.
 * `autoPlaced` 면 기간 저장 뒤 카드를 맡긴 카드로 두어 배치 탐색이 돌게 한다.
 */
function server({ catalog = [preset] as unknown[], autoPlaced = false, failTimeline = false } = {}) {
  let document: any = {
    scenarioId: 'scn_1',
    name: '실제 계획',
    status: 'DRAFT',
    scenarioVersion: 1,
    twinVersion: 3,
    horizonMonths: 12,
    cards: [],
    operatingPolicy: null,
  }
  const writes: { url: string; method: string; body: any }[] = []
  const searches: any[] = []
  const bump = (patch: object) => {
    document = { ...document, ...patch, scenarioVersion: document.scenarioVersion + 1 }
    return Response.json({ scenarioVersion: document.scenarioVersion }, { headers: { ETag: `"${document.scenarioVersion}"` } })
  }
  const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const method = init?.method ?? 'GET'
    const body = init?.body ? JSON.parse(String(init.body)) : null
    if (url.endsWith('/preview'))
      return Response.json({
        resultKind: 'PREVIEW',
        previewStatus: 'READY',
        inputVersion: document.scenarioVersion,
        scenarioVersion: document.scenarioVersion,
        twinVersion: 3,
        monthly: months.map((month) => ({ month, endingBalance: 12000, netCashFlow: 1000 })),
      })
    if (method !== 'GET') writes.push({ url, method, body })
    if (url.includes('/card-presets'))
      return Response.json({
        content: catalog,
        page: { number: 0, size: 100, totalElements: catalog.length, totalPages: catalog.length ? 1 : 0 },
      })
    if (url.includes('?status=DRAFT')) return Response.json({ content: [], page: { totalElements: 0, totalPages: 0 } })
    if (url.endsWith('/scenarios') && method === 'POST') return Response.json({ scenarioId: 'scn_1' })
    if (url.endsWith('/cards') && method === 'POST') {
      const cardId = `card_${document.cards.length + 1}`
      const created = {
        ...body,
        cardId,
        status: 'INCOMPLETE',
        effects: body.effects.map((e: object) => ({ ...e, effectId: `effect_${cardId}` })),
      }
      bump({ cards: [...document.cards, created] })
      return Response.json({ cardId, scenarioVersion: document.scenarioVersion }, { headers: { ETag: '"2"' } })
    }
    if (url.includes('/cards/') && method === 'PATCH') {
      const cardId = url.split('/cards/')[1]
      return bump({ cards: document.cards.map((card: any) => (card.cardId === cardId ? { ...card, ...body } : card)) })
    }
    if (url.endsWith('/timeline') && method === 'PATCH') {
      if (failTimeline && body.moves.length)
        return Response.json(
          { code: 'VERSION_CONFLICT', message: '다른 곳에서 먼저 변경되었습니다.', requestId: 'req_1' },
          { status: 409 },
        )
      return bump({
        operatingPolicy: body.operatingPolicy ?? document.operatingPolicy,
        cards: document.cards.map((card: any) => {
          const move = body.moves.find((m: any) => m.cardId === card.cardId)
          if (!move) return card
          return {
            ...card,
            ...move,
            status: 'READY',
            ...(autoPlaced ? { scheduleMode: 'AUTO_PLACED', allowedMonths: months } : {}),
          }
        }),
      })
    }
    if (url.endsWith('/operating-profile')) {
      searches.push(body)
      return Response.json({ optimizationId: 'opt_1' })
    }
    if (url.includes('/optimizations/')) {
      const source = { scenarioVersion: document.scenarioVersion, twinVersion: 3, engineVersion: 'engine-v1', policyVersion: 'V8_20260924' }
      const move = { cardId: 'card_1', scheduleMode: 'AUTO_PLACED', executionMonths: [months[1]], allowedMonths: months, runDurationMonths: 10 }
      return Response.json({
        optimizationId: 'opt_1',
        scenarioId: 'scn_1',
        scenarioVersion: document.scenarioVersion,
        twinVersion: 3,
        resultState: 'OPTIMAL',
        feasible: true,
        plans: [
          { planId: 'k1', perspective: 'KEEP_RESERVE', approval: { source, operatingPolicy: document.operatingPolicy, moves: [move] } },
        ],
      })
    }
    if (url.endsWith('/simulations'))
      return Response.json({ jobId: 'job_1', type: 'SIMULATION', status: 'QUEUED', scenarioVersion: document.scenarioVersion, twinVersion: 3 })
    if (url.includes('/jobs/'))
      return Response.json({ jobId: 'job_1', type: 'SIMULATION', status: 'RUNNING', scenarioVersion: document.scenarioVersion, twinVersion: 3 })
    return Response.json(document, { headers: { ETag: `"${document.scenarioVersion}"` } })
  })
  vi.stubGlobal('fetch', fetcher)
  const route = (w: { url: string; method: string }) =>
    `${w.method} ${w.url.replace(/^.*\/scenarios/, '/scenarios').replace(/^.*\/card-presets.*$/, '/card-presets')}`
  return { writes, searches, routes: () => writes.map(route) }
}

const view = () => screen.getByTestId('view').textContent

it('offers the autopilot only after the chat card is found, and writes nothing before the click', async () => {
  const { writes } = server()
  setChatHandoff(handoff)
  open()
  expect(await screen.findByText('대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요.')).toBeVisible()
  expect(await screen.findByRole('button', { name: 'AI가 이어서 진행' })).toBeEnabled()
  expect(screen.getByText('카드·기간을 저장하고 결과까지 이어서 진행해요. 유형은 사장님이 골라 주세요.')).toBeVisible()
  expect(await screen.findByRole('button', { name: /1장으로 시작/ })).toBeEnabled()
  expect(writes).toEqual([])
  expect(screen.queryByRole('region', { name: 'AI 자동 진행' })).toBeNull()
})

it('saves the cards then the schedule in order, stops at the type step, and never saves the type by itself', async () => {
  const { writes, routes } = server()
  setChatHandoff(handoff)
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'AI가 이어서 진행' }))

  await waitFor(() => expect(view()).toBe('sim-type'))
  expect(routes()).toEqual([
    'POST /scenarios',
    'POST /scenarios/scn_1/cards',
    'PATCH /scenarios/scn_1/cards/card_1',
    'PATCH /scenarios/scn_1/timeline',
  ])
  // 카드 고르기 "다음" 과 같은 값 — 원 단위 금액 그대로.
  expect(writes[1]!.body).toMatchObject({ presetId: 'hire-part-timer', effects: [{ value: 1_200_000 }] })
  // 기간 "카드 배치하러 가기" 와 같은 값 — 챗봇이 모은 시작 달·기간.
  expect(writes[3]!.body.moves).toEqual([
    expect.objectContaining({ cardId: 'card_1', executionMonths: ['2026-12'], runDurationMonths: 10 }),
  ])
  expect(writes[3]!.body.operatingPolicy).toBeNull()

  // 유형 단계에서 멈춘다 — 강조 문구와 진행 표시.
  expect(await screen.findByText(MESSAGE_TYPE)).toBeVisible()
  const strip = screen.getByRole('region', { name: 'AI 자동 진행' })
  expect(strip).toHaveTextContent('카드 ✓')
  expect(strip).toHaveTextContent('기간 ✓')
  expect(strip.querySelector('[aria-current="step"]')).toHaveTextContent('유형 (사장님 선택)')
  await act(() => new Promise((resolve) => setTimeout(resolve, 50)))
  expect(writes).toHaveLength(4)
  expect(view()).toBe('sim-type')
})

it('continues after the owner saves the type: runs the result for a fixed-month card', async () => {
  const { writes, routes, searches } = server()
  setChatHandoff(handoff)
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'AI가 이어서 진행' }))
  await screen.findByText(MESSAGE_TYPE)

  // 사장님이 유형을 확인하고 저장한다 (기존 버튼).
  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  await waitFor(() => expect(routes()).toContain('POST /scenarios/scn_1/simulations'), { timeout: 4000 })
  expect(routes()).toEqual([
    'POST /scenarios',
    'POST /scenarios/scn_1/cards',
    'PATCH /scenarios/scn_1/cards/card_1',
    'PATCH /scenarios/scn_1/timeline',
    'PATCH /scenarios/scn_1/timeline',
    'POST /scenarios/scn_1/simulations',
  ])
  expect(writes[4]!.body).toMatchObject({ moves: [], operatingPolicy: { profileType: 'KEEP_RESERVE', reserveRatio: 0.3 } })
  expect(writes[5]!.body).toEqual({ scenarioVersion: 5, twinVersion: 3, horizonMonths: 12 })
  // 맡긴 카드가 없으면 탐색하지 않고 저장된 배치 그대로 계산한다.
  expect(searches).toEqual([])
  expect(view()).toBe('sim-place')
  // 결과 계산을 시작하면 자동 진행은 끝난다.
  await waitFor(() => expect(screen.queryByRole('region', { name: 'AI 자동 진행' })).toBeNull())
})

it('waits for the placement search to finish, puts its 1등 on the board, then runs the result', async () => {
  const { writes, routes, searches } = server({ autoPlaced: true })
  setChatHandoff(handoff)
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'AI가 이어서 진행' }))
  await screen.findByText(MESSAGE_TYPE)
  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))

  await waitFor(() => expect(routes()).toContain('POST /scenarios/scn_1/simulations'), { timeout: 4000 })
  expect(searches).toHaveLength(1)
  const after = routes().slice(routes().indexOf('POST /scenarios/scn_1/operating-profile'))
  expect(after).toEqual([
    'POST /scenarios/scn_1/operating-profile',
    'PATCH /scenarios/scn_1/cards/card_1',
    'POST /scenarios/scn_1/simulations',
  ])
  // "결과 보기" 가 올리는 것과 같은 판 — 탐색 1등의 시작 달.
  expect(writes.find((w, i) => i > 4 && w.method === 'PATCH')!.body).toEqual({ executionMonths: [months[1]], locked: false })
})

it('stops at the schedule step when saving fails, and leaves the existing error in place', async () => {
  const { routes } = server({ failTimeline: true })
  setChatHandoff(handoff)
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'AI가 이어서 진행' }))

  expect(await screen.findByText(MESSAGE_STOPPED)).toBeVisible()
  expect(screen.getByRole('alert')).toHaveTextContent('다른 곳에서 먼저 변경되었습니다.')
  expect(view()).toBe('sim-when')
  expect(screen.queryByRole('region', { name: 'AI 자동 진행' })).toBeNull()
  // 다시 시도하지 않는다 — 기간 저장은 한 번뿐.
  await act(() => new Promise((resolve) => setTimeout(resolve, 50)))
  expect(routes().filter((r) => r.endsWith('/timeline'))).toHaveLength(1)
})

it('stops at the schedule step when the chat gave no start month (the step asks the owner)', async () => {
  const { routes } = server()
  setChatHandoff({ ...handoff, startMonth: null })
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'AI가 이어서 진행' }))

  expect(await screen.findByText(MESSAGE_STOPPED)).toBeVisible()
  expect(screen.getByRole('alert')).toHaveTextContent('카드 시작 연월과 기간을 확인해 주세요.')
  expect(view()).toBe('sim-when')
  expect(routes().some((r) => r.endsWith('/timeline'))).toBe(false)
})

it('stops when the owner presses 멈추기', async () => {
  const { routes } = server()
  setChatHandoff(handoff)
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'AI가 이어서 진행' }))
  await screen.findByText(MESSAGE_TYPE)
  await userEvent.click(screen.getByRole('button', { name: '멈추기' }))

  expect(screen.getByText(MESSAGE_STOPPED)).toBeVisible()
  expect(screen.queryByText(MESSAGE_TYPE)).toBeNull()
  expect(screen.queryByRole('region', { name: 'AI 자동 진행' })).toBeNull()
  // 멈춘 뒤 사장님이 유형을 저장해도 배치 화면에서 결과를 대신 누르지 않는다.
  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  await waitFor(() => expect(view()).toBe('sim-place'))
  await act(() => new Promise((resolve) => setTimeout(resolve, 300)))
  expect(routes()).not.toContain('POST /scenarios/scn_1/simulations')
})

it('saves every chat plan of a basket, then both schedules in one timeline, and stops at the type step', async () => {
  // 같은 인력 탭의 두 번째 카드 (Spec 2026-09-27-chat-plan-basket 화면 3).
  const employee = { ...preset, presetId: 'hire-employee', title: '직원 채용' }
  const employeePlan = { presetId: 'hire-employee', title: '직원 채용', amount: 2_500_000, startMonth: '2027-01', durationMonths: null }
  const { writes, routes } = server({ catalog: [preset, employee] })
  setChatHandoff({ ...handoff, items: [handoff, employeePlan] })
  open()
  expect(await screen.findByRole('button', { name: /2장으로 시작/ })).toBeEnabled()
  expect(writes).toEqual([])
  await userEvent.click(screen.getByRole('button', { name: 'AI가 이어서 진행' }))

  await waitFor(() => expect(view()).toBe('sim-type'))
  expect(routes()).toEqual([
    'POST /scenarios',
    'POST /scenarios/scn_1/cards',
    'POST /scenarios/scn_1/cards',
    'PATCH /scenarios/scn_1/cards/card_1',
    'PATCH /scenarios/scn_1/cards/card_2',
    'PATCH /scenarios/scn_1/timeline',
  ])
  expect(writes[1]!.body).toMatchObject({ presetId: 'hire-part-timer', effects: [{ value: 1_200_000 }] })
  expect(writes[2]!.body).toMatchObject({ presetId: 'hire-employee', effects: [{ value: 2_500_000 }] })
  // 기간을 말하지 않은 반복 카드는 계산 기간 끝까지 (2027-01 부터 9개월).
  expect(writes[5]!.body.moves).toEqual([
    expect.objectContaining({ cardId: 'card_1', executionMonths: ['2026-12'], runDurationMonths: 10 }),
    expect.objectContaining({ cardId: 'card_2', executionMonths: ['2027-01'], runDurationMonths: 9 }),
  ])
  expect(await screen.findByText(MESSAGE_TYPE)).toBeVisible()
  await act(() => new Promise((resolve) => setTimeout(resolve, 50)))
  expect(writes).toHaveLength(6)
})

it('does not offer the autopilot when the chat card is not in the catalog', async () => {
  const { writes } = server({ catalog: [] })
  setChatHandoff({ ...handoff, presetId: 'no-such-card' })
  open()
  expect(await screen.findByText(/카드를 목록에서 찾지 못했어요/)).toBeVisible()
  expect(screen.queryByRole('button', { name: 'AI가 이어서 진행' })).toBeNull()
  expect(writes).toEqual([])
})
