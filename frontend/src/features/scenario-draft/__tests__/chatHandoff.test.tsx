import { useState } from 'react'
import { cleanup, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { useSession } from '@/features/auth'
import { LiveScenarioEditor } from '../LiveScenarioEditor'
import { peekChatHandoff, setChatHandoff, takeChatHandoff, type ChatHandoffItem } from '../chatHandoff'

// 챗봇 → 시뮬레이션 채워서 열기 (Spec 2026-09-27-chat-agent-and-area-insights 화면 4).
// 넘겨받은 조건은 로컬 입력만 채우고, 저장은 사장님이 "다음" 을 누를 때만 한다 (FR-AI-020).

const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const months = [
  '2026-10', '2026-11', '2026-12', '2027-01', '2027-02', '2027-03',
  '2027-04', '2027-05', '2027-06', '2027-07', '2027-08', '2027-09',
]
const empty = {
  scenarioId: 'scn_1',
  name: '실제 계획',
  status: 'DRAFT',
  scenarioVersion: 1,
  twinVersion: 3,
  horizonMonths: 12,
  cards: [] as unknown[],
  operatingPolicy: null,
}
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
      <LiveScenarioEditor scope={scope} simulationReady twinVersion={3} months={months} view={view} onGo={setView} />
    )
  }
  return renderPrototype(<Harness />)
}

/** 초안이 없는 서버 흉내. 쓰기 요청과 카드 목록 조회 수를 기록한다. */
function server({ catalog = [preset] as unknown[] } = {}) {
  let document: any = structuredClone(empty)
  const writes: { url: string; method: string; body: any }[] = []
  const reads = { catalog: 0 }
  const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const method = init?.method ?? 'GET'
    if (method !== 'GET') writes.push({ url, method, body: init?.body ? JSON.parse(String(init.body)) : null })
    if (url.includes('/card-presets')) {
      reads.catalog++
      return Response.json({
        content: catalog,
        page: { number: 0, size: 100, totalElements: catalog.length, totalPages: catalog.length ? 1 : 0 },
      })
    }
    if (url.includes('?status=DRAFT'))
      return Response.json({ content: [], page: { totalElements: 0, totalPages: 0 } })
    if (url.endsWith('/scenarios') && method === 'POST') return Response.json({ scenarioId: 'scn_1' })
    if (url.endsWith('/cards') && method === 'POST') {
      const body = JSON.parse(String(init!.body))
      const cardId = `card_${document.cards.length + 1}`
      document = {
        ...document,
        scenarioVersion: document.scenarioVersion + 1,
        cards: [
          ...document.cards,
          {
            ...body,
            cardId,
            status: 'INCOMPLETE',
            missingFields: ['executionMonths'],
            effects: body.effects.map((e: object) => ({ ...e, effectId: 'effect_1' })),
          },
        ],
      }
      return Response.json({ cardId, scenarioVersion: document.scenarioVersion }, { headers: { ETag: '"2"' } })
    }
    if (url.includes('/cards/') && method === 'PATCH') {
      const body = JSON.parse(String(init!.body))
      document = {
        ...document,
        scenarioVersion: document.scenarioVersion + 1,
        cards: document.cards.map((card: any) => ({ ...card, ...body })),
      }
      return Response.json({ scenarioVersion: document.scenarioVersion })
    }
    if (url.endsWith('/timeline') && method === 'PATCH') {
      const body = JSON.parse(String(init!.body))
      document = {
        ...document,
        scenarioVersion: document.scenarioVersion + 1,
        cards: document.cards.map((card: any) => ({ ...card, ...body.moves.find((m: any) => m.cardId === card.cardId) })),
      }
      return Response.json({ scenarioVersion: document.scenarioVersion })
    }
    return Response.json(document, { headers: { ETag: '"2"' } })
  })
  vi.stubGlobal('fetch', fetcher)
  return { writes, reads }
}

it('fills the pick step from the chat once, without any write, and saves only when the owner presses next', async () => {
  const { writes, reads } = server()
  setChatHandoff(handoff)
  open()

  expect(await screen.findByText('대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요.')).toBeVisible()
  // 카드 목록 조회(GET)는 확인용 한 번 + 카드 고르기 화면의 뒤 확인 한 번까지다.
  expect(reads.catalog).toBeLessThanOrEqual(2)
  // 카드가 골라져 있고 금액은 원 → 만원으로만 바뀌었다. 나가는 돈이라 음수로 보인다.
  expect(await screen.findByRole('button', { name: /1장으로 시작/ })).toBeEnabled()
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('-120만원')
  // 채우는 동안 아무것도 저장하지 않았다.
  expect(writes).toEqual([])
  // 한 번만 쓴다 — 편집기가 읽고 비웠다.
  expect(peekChatHandoff()).toBeNull()

  await userEvent.click(screen.getByRole('button', { name: /1장으로 시작/ }))
  // 시작 달 단계는 넘겨받은 시작 달을 골라 둔다.
  await waitFor(() => expect(screen.getByRole('button', { name: '2026-12 시작' })).toHaveAttribute('aria-pressed', 'true'))
  const card = writes.find((w) => w.url.endsWith('/cards') && w.method === 'POST')!
  expect(card.body).toMatchObject({ presetId: 'hire-part-timer', effects: [{ value: 1_200_000 }] })

  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  await waitFor(() => expect(writes.some((w) => w.url.endsWith('/timeline'))).toBe(true))
  const timeline = writes.find((w) => w.url.endsWith('/timeline'))!
  expect(timeline.body.moves).toEqual([
    expect.objectContaining({ cardId: 'card_1', executionMonths: ['2026-12'], runDurationMonths: 10 }),
  ])
})

it('opens with only the chat card picked even when a resumed draft holds older cards', async () => {
  const ads = { ...preset, presetId: 'run-ads', actionType: 'AD_CAMPAIGN', title: '광고', category: 'MARKETING' }
  const stored = {
    kind: 'DECISION',
    scheduleMode: 'USER_SELECTED',
    allowedMonths: [],
    cardId: 'card_old',
    presetId: 'run-ads',
    title: '저장 광고',
    category: 'MARKETING',
    actionType: 'AD_CAMPAIGN',
    status: 'READY',
    executionMonths: ['2026-11'],
    runDurationMonths: 1,
    locked: false,
    effects: [
      {
        enabled: true,
        inputMode: 'DIRECT',
        effectId: 'effect_old',
        effectRole: 'DIRECT',
        effectType: 'RECURRING_EXPENSE',
        valueUnit: 'KRW',
        direction: 'INCREASE',
        amountBasis: 'MONTHLY',
        value: 500_000,
        confirmedByUser: true,
      },
    ],
  }
  const writes: string[] = []
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    if (init?.method && init.method !== 'GET') writes.push(url)
    if (url.includes('/card-presets'))
      return Response.json({ content: [preset, ads], page: { number: 0, size: 100, totalElements: 2, totalPages: 1 } })
    if (url.includes('?status=DRAFT'))
      return Response.json({ content: [empty], page: { number: 0, size: 1, totalElements: 1, totalPages: 1 } })
    return Response.json({ ...empty, cards: [stored] }, { headers: { ETag: '"1"' } })
  }))
  setChatHandoff(handoff)
  open()
  // "이 조건 그대로" — 이어 쓰는 초안의 카드(저장 광고)는 고르지 않고 대화의 카드(알바 채용)만 고른다.
  expect(await screen.findByRole('button', { name: /1장으로 시작/ })).toBeEnabled()
  expect(screen.getByText('대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요.')).toBeVisible()
  expect(writes).toEqual([])
})

it('asks the owner to pick the card when the chat card is not in the catalog', async () => {
  const { writes } = server({ catalog: [] })
  setChatHandoff({ ...handoff, presetId: 'no-such-card' })
  open()
  expect(await screen.findByText(/「알바 채용」 카드를 목록에서 찾지 못했어요. 카드를 직접 골라 주세요./)).toBeVisible()
  expect(await screen.findByRole('button', { name: /카드를 골라주세요/ })).toBeDisabled()
  expect(writes).toEqual([])
})

// ── 계획 바구니 (Spec 2026-09-27-chat-plan-basket 화면 3) ──

// 같은 인력 탭에 보이는 두 번째 카드.
const employee = { ...preset, presetId: 'hire-employee', title: '직원 채용' }
const basketHandoff = (items: ChatHandoffItem[]) => ({ ...items[0]!, items })
const employeePlan = { presetId: 'hire-employee', title: '직원 채용', amount: 2_500_000, startMonth: '2027-01', durationMonths: null }

it('fills every chat plan in the catalog with its amount, without any write, and saves both on next', async () => {
  const { writes } = server({ catalog: [preset, employee] })
  setChatHandoff(basketHandoff([handoff, employeePlan]))
  open()

  expect(await screen.findByText('대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요.')).toBeVisible()
  expect(await screen.findByRole('button', { name: /2장으로 시작/ })).toBeEnabled()
  const amounts = screen.getAllByTitle('금액 고치기').map((node) => node.textContent)
  expect(amounts).toEqual(expect.arrayContaining(['매월-120만원', '매월-250만원']))
  expect(screen.queryByTestId('chat-handoff-missed')).toBeNull()
  expect(writes).toEqual([])
  expect(peekChatHandoff()).toBeNull()

  await userEvent.click(screen.getByRole('button', { name: /2장으로 시작/ }))
  await waitFor(() => expect(writes.filter((w) => w.url.endsWith('/cards') && w.method === 'POST')).toHaveLength(2))
  const cards = writes.filter((w) => w.url.endsWith('/cards') && w.method === 'POST').map((w) => w.body)
  expect(cards).toEqual([
    expect.objectContaining({ presetId: 'hire-part-timer', effects: [expect.objectContaining({ value: 1_200_000 })] }),
    expect.objectContaining({ presetId: 'hire-employee', effects: [expect.objectContaining({ value: 2_500_000 })] }),
  ])
})

it('skips a chat plan that is not in the catalog and names it in the banner', async () => {
  const { writes } = server({ catalog: [preset] })
  setChatHandoff(basketHandoff([handoff, { ...employeePlan, presetId: 'no-such-card', title: '장비 렌탈' }]))
  open()

  expect(await screen.findByText('대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요.')).toBeVisible()
  expect(screen.getByTestId('chat-handoff-missed')).toHaveTextContent(
    '대화에서 말한 「장비 렌탈」 카드는 목록에서 찾지 못했어요. 직접 골라 주세요.',
  )
  expect(await screen.findByRole('button', { name: /1장으로 시작/ })).toBeEnabled()
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('-120만원')
  // 아는 카드가 하나라도 있으면 [AI가 이어서 진행]을 둔다.
  expect(screen.getByRole('button', { name: 'AI가 이어서 진행' })).toBeEnabled()
  expect(writes).toEqual([])
})

it('opens the pick step unchanged when there is no chat handoff', async () => {
  server()
  open()
  expect(await screen.findByText('알바 채용')).toBeVisible()
  expect(screen.queryByTestId('chat-handoff-banner')).toBeNull()
  expect(screen.getByRole('button', { name: /카드를 골라주세요/ })).toBeDisabled()
})
