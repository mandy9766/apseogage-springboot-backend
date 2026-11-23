import { useState } from 'react'
import { cleanup, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { useSession } from '@/features/auth'
import { twinApi } from '@/features/twin/api'
import type { Baseline } from '@/features/twin/model'
import { LiveScenarioEditor } from '../LiveScenarioEditor'
const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const empty = {
  scenarioId: 'scn_1',
  name: '실제 계획',
  status: 'DRAFT',
  scenarioVersion: 1,
  twinVersion: 3,
  horizonMonths: 12,
  cards: [],
  operatingPolicy: null,
}
const preset = {
  presetId: 'preset_hire',
  actionType: 'HIRE_EMPLOYEE',
  title: '서버 직원 채용',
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
    {
      effectRole: 'DIRECT',
      effectType: 'RECURRING_EXPENSE',
      required: true,
      valueModes: ['DIRECT'],
      valueUnit: 'KRW',
      rateBasis: null,
    },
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
afterEach(() => {
  cleanup()
  sessionStorage.clear()
  localStorage.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
})
function open(initialView = 'sim-pick', simulationReady = true, baseline?: Baseline) {
  useSession.getState().signIn(
    {
      accessToken: 'a',
      refreshToken: 'r',
      user: { userId: 'usr_1', nickname: '사장', email: null },
    },
    false,
  )
  function Harness() {
    const [view, setView] = useState(initialView)
    const ready = simulationReady
    return (
      <>
      <LiveScenarioEditor
        scope={scope}
        simulationReady={ready}
        twinVersion={3}
        baseline={baseline}
        months={[
          '2026-10',
          '2026-11',
          '2026-12',
          '2027-01',
          '2027-02',
          '2027-03',
          '2027-04',
          '2027-05',
          '2027-06',
          '2027-07',
          '2027-08',
          '2027-09',
        ]}
        view={view}
        onGo={setView}
      />
      </>
    )
  }
  return renderPrototype(<Harness />)
}
it.each([true, false])('opens card selection from the guide without creating a draft (ready=%s)', async (ready) => {
  const fetcher = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('/card-presets')) return Response.json({ content: [preset], page: { number: 0, size: 100, totalElements: 1, totalPages: 1 } })
    if (url.includes('?status=DRAFT')) return Response.json({ content: [], page: { totalElements: 0, totalPages: 0 } })
    return Response.json({})
  })
  vi.stubGlobal('fetch', fetcher)
  open('sim-intro', ready)
  await userEvent.click(await screen.findByRole('button', { name: /시뮬레이션 시작하기/ }))
  expect(await screen.findByText('서버 직원 채용')).toBeVisible()
  expect(screen.queryByRole('button', { name: '계획 시작' })).not.toBeInTheDocument()
  expect(fetcher.mock.calls.some(call => (call as unknown as [unknown, RequestInit])[1]?.method === 'POST')).toBe(false)
})
it('creates, restores and continues with a custom card through the public API', async () => {
  let document: any = structuredClone(empty)
  const requests: RequestInit[] = []
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    if (url.includes('/card-presets')) return Response.json({content:[], page:{number:0,size:100,totalElements:0,totalPages:0}})
    if (url.includes('/card-effect-recommendations')) return Response.json({
      status: 'AVAILABLE',
      suggestions: [{ effectType: 'ONE_TIME_EXPENSE', limitations: [] }],
      limitations: [],
    })
    if (url.includes('?status=DRAFT')) return Response.json({content:[{scenarioId:'scn_1'}],page:{totalElements:1,totalPages:1}})
    if (url.endsWith('/cards') && init?.method === 'POST') {
      requests.push(init)
      const body = JSON.parse(String(init.body))
      document = {...empty, scenarioVersion:2, cards:[{...body, cardId:'custom_1',status:'INCOMPLETE',missingFields:['executionMonths'],effects:body.effects.map((e: object)=>({...e,effectId:'effect_custom'}))}]}
      return Response.json({cardId:'custom_1',scenarioVersion:2},{headers:{ETag:'"2"'}})
    }
    return Response.json(document,{headers:{ETag:'"2"'}})
  }))
  const first = open()
  await screen.findByText('카드 고르기')
  await userEvent.click(await screen.findByRole('button', { name: /직접 입력/ }))
  const name = screen.getByPlaceholderText('무엇을 하실 건가요? (예: 커피 트럭 운영)')
  expect(name).toBeEnabled()
  await userEvent.type(name,'새 광고')
  await userEvent.click(screen.getByRole('button',{name:'카드 만들기'}))
  await screen.findByLabelText('카드 분류')
  await userEvent.selectOptions(screen.getByLabelText('적용 방식'),'ONE_TIME_EXPENSE')
  await userEvent.type(screen.getByLabelText('직접 카드 금액 (만원)'),'0.0003')
  await userEvent.click(screen.getByRole('button',{name:/^전체/}))
  await userEvent.click(screen.getByRole('button',{name:/직접 입력/}))
  expect(screen.getByLabelText('카드 이름')).toHaveValue('새 광고')
  await userEvent.click(screen.getByRole('button',{name:'카드 저장'}))
  await screen.findAllByText('새 광고')
  expect(requests).toHaveLength(1)
  expect(JSON.parse(String(requests[0]!.body))).toMatchObject({
    actionType: 'CUSTOM',
    effects: [{ value: 3 }],
  })
  first.unmount()
  open()
  await userEvent.click(await screen.findByRole('button', { name: /직접 입력/ }))
  await screen.findAllByText('새 광고')
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('0.0003')
  await userEvent.click(screen.getByRole('button', { name: /1장으로 시작/ }))
  await screen.findByRole('button', { name: '2026-10 시작' })
  expect(requests).toHaveLength(1)
})
it.each([[true, true], [false, true], [false, false], [true, false]])('saves confirmed cards before showing dated schedule (existing draft=%s, ready=%s)', async (hasDraft, ready) => {
  let document: any = structuredClone(empty)
  const allUrls: string[] = []
  const requests: RequestInit[] = []
  const creates: RequestInit[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      allUrls.push(url)
      if (url.endsWith('/timeline') && init?.method === 'PATCH') {
        const body = JSON.parse(String(init.body))
        document = {...document, scenarioVersion:document.scenarioVersion+1, operatingPolicy:body.operatingPolicy,
          cards:document.cards.map((card:any) => ({...card,...body.moves.find((move:any)=>move.cardId===card.cardId)}))}
        return Response.json({scenarioVersion:document.scenarioVersion})
      }
      if (url.endsWith('/cards/card_1') && init?.method === 'PATCH') {
        const body = JSON.parse(String(init.body))
        document = {...document, scenarioVersion:document.scenarioVersion+1,
          cards:document.cards.map((card:any)=>({...card,...body}))}
        return Response.json({scenarioVersion:document.scenarioVersion})
      }
      if (url.endsWith('/scenarios') && init?.method === 'POST') {
        creates.push(init)
        return Response.json({ scenarioId: 'scn_1' })
      }
      if (url.includes('/card-presets'))
        return Response.json({
          content: [preset],
          page: { number: 0, size: 100, totalElements: 1, totalPages: 1 },
        })
      if (url.endsWith('/cards') && init?.method === 'POST') {
        requests.push(init)
        const body = JSON.parse(String(init.body))
        document = {
          ...empty,
          scenarioVersion: 2,
          cards: [
            {
              ...body,
              cardId: 'card_1',
              status: 'INCOMPLETE',
              effects: body.effects.map((e: unknown) => ({
                ...(e as object),
                effectId: 'effect_1',
              })),
              missingFields: ['executionMonths'],
            },
          ],
        }
        return Response.json({ cardId: 'card_1', scenarioVersion: 2 }, { headers: { ETag: '"2"' } })
      }
      if (url.includes('?status=DRAFT'))
        return Response.json({
          content: hasDraft ? [{ scenarioId: 'scn_1' }] : [],
          page: { totalElements: hasDraft ? 1 : 0, totalPages: hasDraft ? 1 : 0 },
        })
      return Response.json(document, { headers: { ETag: '"2"' } })
    }),
  )
  open('sim-pick', ready)
  await screen.findByText('서버 직원 채용')
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('—')
  await userEvent.click(screen.getByTitle('금액 고치기'))
  await userEvent.type(
    screen.getByRole('textbox', { name: '서버 직원 채용 금액 (만원)' }),
    '1.5{Enter}',
  )
  await userEvent.click(screen.getByRole('button', { name: '담기' }))
  await userEvent.click(screen.getByRole('button', { name: /1장으로 시작/ }))
  if (!ready) {
    expect(screen.queryByRole('button', { name: '가정 확인하고 준비하기' })).not.toBeInTheDocument()
    expect(screen.queryByText(/시뮬레이션 조건을 준비/)).not.toBeInTheDocument()
  }
  await waitFor(() =>
    expect(screen.getByRole('button', { name: '2026-10 시작' })).toBeInTheDocument(),
  )
  expect(requests).toHaveLength(1)
  expect(creates).toHaveLength(hasDraft ? 0 : 1)
  expect(JSON.parse(String(requests[0]?.body)).effects[0].value).toBe(15000)
  expect(screen.getByRole('button', { name: /카드 배치하러 가기/ })).toBeDisabled()
  if (!ready) {
    await userEvent.click(screen.getByRole('button',{name:'2026-10 시작'}))
    await userEvent.click(screen.getByRole('button',{name:/카드 배치하러 가기/}))
    await screen.findByText('무엇을 먼저 챙길까요?')
    await userEvent.click(screen.getByRole('button',{name:/카드 배치하러 가기/}))
    expect(await screen.findByText('1년 배치')).toBeVisible()
    expect(screen.getByRole('button',{name:/서버 직원 채용 배치 1회차/})).toBeEnabled()
    expect(allUrls.some(url=>/analys|baseline-calculation|simulations/.test(url))).toBe(false)
    expect(allUrls.some(url=>url.endsWith('/preview'))).toBe(true)
  }
})
it('omits the new-plan action without discarding the saved draft', async () => {
  const deleted = vi.fn()
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'DELETE') deleted()
      const url = String(input)
      if (url.includes('card-presets'))
        return Response.json({
          content: [],
          page: { number: 0, size: 100, totalElements: 0, totalPages: 0 },
        })
      return url.includes('?status=')
        ? Response.json({
            content: [{ scenarioId: 'scn_1' }],
            page: { totalElements: 1, totalPages: 1 },
          })
        : Response.json(empty, { headers: { ETag: '"1"' } })
    }),
  )
  open()
  await screen.findByText(/저장된 초안/)
  expect(screen.queryByRole('button', { name: '새 계획' })).not.toBeInTheDocument()
  expect(deleted).not.toHaveBeenCalled()
})

it.each(['KEEP_RESERVE', 'MAX_REVENUE'])(
  'persists %s policy then previews and submits the exact saved version',
  async (profileType) => {
    let version = 2
    const writes: { url: string; body: any }[] = []
    const months = Array.from(
      { length: 12 },
      (_, i) => `${2026 + Math.floor((9 + i) / 12)}-${String(((9 + i) % 12) + 1).padStart(2, '0')}`,
    )
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        if (url.includes('?status='))
          return Response.json({
            content: [{ scenarioId: 'scn_1' }],
            page: { totalElements: 1, totalPages: 1 },
          })
        if (init?.method === 'PATCH') {
          writes.push({ url, body: JSON.parse(String(init.body)) })
          version++
          return Response.json({ scenarioVersion: version })
        }
        if (url.endsWith('/preview'))
          return Response.json({
            resultKind: 'PREVIEW',
            previewStatus: 'READY',
            inputVersion: version,
            scenarioVersion: version,
            twinVersion: 3,
            monthly: months.map((month) => ({ month, endingBalance: 12000, netCashFlow: -7000 })),
          })
        if (url.endsWith('/simulations')) {
          writes.push({ url, body: JSON.parse(String(init?.body)) })
          return Response.json({
            jobId: 'job_1',
            type: 'SIMULATION',
            status: 'QUEUED',
            scenarioVersion: version,
            twinVersion: 3,
          })
        }
        if (url.includes('/jobs/'))
          return Response.json({
            jobId: 'job_1',
            type: 'SIMULATION',
            status: 'RUNNING',
            scenarioVersion: version,
            twinVersion: 3,
          })
        return Response.json(
          { ...empty, scenarioVersion: version },
          { headers: { ETag: `"${version}"` } },
        )
      }),
    )
    open('sim-type')
    if (profileType === 'MAX_REVENUE')
      await userEvent.click(await screen.findByRole('button', { name: '최고 매출형' }))
    await userEvent.click(await screen.findByRole('button', { name: /카드 배치하러 가기/ }))
    await waitFor(() => expect(screen.getByRole('button', { name: /결과 보기/ })).toBeEnabled())
    // V8 — 두 유형 모두 확인한 비율을 보낸다 (FR-SCN-027 · BR-046).
    expect(writes[0]?.body.operatingPolicy).toEqual({
      profileType,
      reserveRatio: 0.3,
      basis: 'BASELINE_NET_CASHFLOW',
      targetMetric: 'MONTH_NET_CASHFLOW',
      policyVersion: 'V8_20260924',
    })
    expect(screen.getByRole('region', { name: '월별 예상 잔액 그래프 스크롤' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /결과 보기/ }))
    await userEvent.click(screen.getByRole('button', { name: '이 배치로 확정' }))
    await waitFor(() => expect(writes.some((w) => w.url.endsWith('/simulations'))).toBe(true))
    expect(writes.at(-1)?.body).toEqual({ scenarioVersion: 3, twinVersion: 3, horizonMonths: 12 })
  },
)

it('requests the saved draft preview even when the current Twin readiness is false', async () => {
  const fetcher = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('?status=DRAFT'))
      return Response.json({
        content: [empty],
        page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
      })
    if (url.endsWith('/scenarios/scn_1')) return Response.json(empty, { headers: { ETag: '"1"' } })
    if (url.endsWith('/preview')) return Response.json({
      resultKind: 'PREVIEW', previewStatus: 'READY', inputVersion: 1,
      scenarioVersion: 1, twinVersion: 3,
      monthly: Array.from({ length: 12 }, (_, i) => ({
        month: `${2026 + Math.floor((9 + i) / 12)}-${String(((9 + i) % 12) + 1).padStart(2, '0')}`,
        endingBalance: 12000, netCashFlow: 0,
      })),
    })
    throw Error(`Unexpected ${url}`)
  })
  vi.stubGlobal('fetch', fetcher)
  open('sim-place', false)
  expect(await screen.findByText('실제 계획 · 저장된 초안')).toHaveClass('prototype-sr-only')
  await waitFor(() => expect(screen.getByRole('button', { name: /결과 보기/ })).toBeEnabled())
  expect(screen.getByText('AI 추천 배치')).toBeVisible()
  expect(fetcher.mock.calls.some(([url]) => String(url).includes('/preview'))).toBe(true)
})

it('explains a missing server baseline and offers recovery without rerunning transaction classification', async () => {
  const fetcher = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('?status=DRAFT')) return Response.json({ content: [empty], page: { totalElements: 1, totalPages: 1 } })
    if (url.endsWith('/preview')) return Response.json({ code: 'TWIN_NOT_READY', message: 'not ready', requestId: 'qa' }, { status: 409 })
    return Response.json(empty, { headers: { ETag: '"1"' } })
  })
  vi.stubGlobal('fetch', fetcher)
  open('sim-place', false)
  expect(await screen.findByRole('button', { name: '가게 자료 확인' })).toBeVisible()
  expect(screen.getByRole('button', { name: /결과 보기/ })).toBeDisabled()
  await userEvent.click(screen.getByRole('button', { name: '다시 시도' }))
  await waitFor(() => expect(fetcher.mock.calls.filter(([url]) => String(url).endsWith('/preview'))).toHaveLength(2))
  expect(fetcher.mock.calls.some(([url]) => /analys|baseline-calculation|simulations/.test(String(url)))).toBe(false)
})

it('keeps live editor in one full-width column and blocks presets without an action mapping', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/card-presets'))
        return Response.json({
          content: [{ ...preset, actionType: null, title: '외주 활용' }],
          page: { number: 0, size: 100, totalElements: 1, totalPages: 1 },
        })
      if (url.includes('?status=DRAFT'))
        return Response.json({
          content: [empty],
          page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
        })
      return Response.json(empty, { headers: { ETag: '"1"' } })
    }),
  )
  open()
  expect(await screen.findByRole('button', { name: '담기' })).toBeDisabled()
  expect(screen.getByText(/입력한 내용은 다음 단계로 이동할 때 저장/)).toBeVisible()
  expect(screen.getByText('실제 계획 · 저장된 초안').closest('.live-scenario-editor')).toHaveStyle({
    flexDirection: 'column',
    width: '100%',
  })
})

it('shows no sample curve or cards while the actual placement preview is unavailable', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/preview')) return new Promise<Response>(() => {})
      if (url.includes('?status=DRAFT'))
        return Response.json({
          content: [empty],
          page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
        })
      return Response.json(empty, { headers: { ETag: '"1"' } })
    }),
  )
  open('sim-place')
  expect(await screen.findByText('지금 계획을 계산하는 중이에요.')).toBeVisible()
  expect(screen.getByRole('button', { name: /결과 보기/ })).toBeDisabled()
  expect(screen.getByText('AI 추천 배치')).toBeVisible()
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(screen.queryByText('직원 채용')).not.toBeInTheDocument()
  expect(screen.queryByText('매장 리모델링')).not.toBeInTheDocument()
})

it.each(['loading', 'error', 'missing-schedule'])(
  'keeps the placement shell and saved card values for %s',
  async (condition) => {
    const card = {
      cardId: 'saved_ad',
      title: '저장한 광고',
      kind: 'DECISION',
      actionType: 'ADVERTISING',
      status: 'INCOMPLETE',
      locked: false,
      scheduleMode: 'USER_SELECTED',
      allowedMonths: [],
      executionMonths: condition === 'missing-schedule' ? [] : ['2026-10'],
      runDurationMonths: condition === 'missing-schedule' ? null : 1,
      effects: [
        {
          effectId: 'direct_ad',
          effectRole: 'DIRECT',
          effectType: 'ONE_TIME_EXPENSE',
          enabled: true,
          inputMode: 'DIRECT',
          value: 765432,
          valueUnit: 'KRW',
          direction: 'INCREASE',
          amountBasis: 'TOTAL',
          confirmedByUser: true,
        },
      ],
    }
    const fetcher = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.endsWith('/preview')) {
        if (condition === 'loading') return new Promise<Response>(() => {})
        if (condition === 'error')
          return Response.json({ code: 'INCOMPLETE_CARD_EXISTS' }, { status: 422 })
        return Response.json({
          resultKind: 'PREVIEW',
          previewStatus: 'READY',
          inputVersion: 1,
          scenarioVersion: 1,
          twinVersion: 3,
          monthly: Array.from({ length: 12 }, (_, i) => ({
            month: `${2026 + Math.floor((9 + i) / 12)}-${String(((9 + i) % 12) + 1).padStart(2, '0')}`,
            endingBalance: 500000,
            netCashFlow: 0,
          })),
        })
      }
      if (url.includes('?status=DRAFT'))
        return Response.json({ content: [empty], page: { totalElements: 1, totalPages: 1 } })
      return Response.json({ ...empty, cards: [card] }, { headers: { ETag: '"1"' } })
    })
    vi.stubGlobal('fetch', fetcher)
    open('sim-place')
    await screen.findByText('AI 추천 배치')
    if (condition === 'error') await screen.findByText('미리보기를 계산하지 못했어요.')
    if (condition === 'missing-schedule')
      await screen.findByText('카드의 시작 달과 기간을 이전 단계에서 확인해 주세요.')
    expect(screen.getAllByText('저장한 광고').length).toBeGreaterThan(0)
    expect(screen.getByText('-76.5432만원')).toBeVisible()
    expect(screen.getByRole('button', { name: /결과 보기/ })).toBeDisabled()
    // 지금 배치 저장은 브라우저 버전 칩이다 — 눌러도 서버에 쓰지 않는다 (Spec 2026-09-25 F-11)
    await userEvent.click(screen.getByRole('button', { name: '지금 배치 저장' }))
    expect(
      fetcher.mock.calls.some((call) =>
        // 미리보기(CARD-08)는 저장하지 않는 POST 라 쓰기가 아니다
        !String(call[0]).endsWith('/preview') &&
        ['PATCH', 'POST', 'PUT'].includes((call as unknown as [unknown, RequestInit?])[1]?.method ?? ''),
      ),
    ).toBe(false)
    expect(screen.getByRole('button', { name: /1년 매출이 가장 많아지게/ })).toBeDisabled()
    expect(screen.queryByText('매장 리모델링')).not.toBeInTheDocument()
    expect(fetcher.mock.calls.some(([url]) => String(url).endsWith('/simulations'))).toBe(false)
  },
)

it('keeps local card input without a redundant guide action', async () => {
  const writes = vi.fn()
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (init?.method && init.method !== 'GET') writes()
      if (url.includes('/card-presets'))
        return Response.json({
          content: [preset],
          page: { number: 0, size: 100, totalElements: 1, totalPages: 1 },
        })
      if (url.includes('?status=DRAFT'))
        return Response.json({ content: [empty], page: { totalElements: 1, totalPages: 1 } })
      return Response.json(empty, { headers: { ETag: '"1"' } })
    }),
  )
  open()
  await userEvent.click(await screen.findByTitle('금액 고치기'))
  await userEvent.type(
    screen.getByRole('textbox', { name: '서버 직원 채용 금액 (만원)' }),
    '123.45{Enter}',
  )
  expect(screen.queryByRole('button', { name: '사용법 보기' })).not.toBeInTheDocument()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('123.45')
  expect(writes).not.toHaveBeenCalled()
})

it('resumes separate stored cards from the same preset with names and amounts across back/forward navigation', async () => {
  const cards = [1, 2].map((i) => ({
    kind: 'DECISION',
    scheduleMode: 'USER_SELECTED',
    allowedMonths: [],
    cardId: 'card_saved_' + i,
    presetId: preset.presetId,
    title: '저장 직원 ' + i,
    category: 'STAFF',
    actionType: 'EMPLOYEE_HIRING',
    status: 'READY',
    executionMonths: ['2026-10'],
    runDurationMonths: 1,
    locked: false,
    effects: [
      {
        enabled: true,
        inputMode: 'DIRECT',
        effectId: 'effect_' + i,
        effectRole: 'DIRECT',
        effectType: 'RECURRING_EXPENSE',
        valueUnit: 'KRW',
        direction: 'INCREASE',
        amountBasis: 'MONTHLY',
        value: 2800000,
        confirmedByUser: true,
      },
    ],
  }))
  const writes: { url: string; body: any }[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/card-presets'))
        return Response.json({
          content: [preset],
          page: { number: 0, size: 100, totalElements: 1, totalPages: 1 },
        })
      if (init?.method === 'PATCH') {
        writes.push({ url, body: JSON.parse(String(init.body)) })
        return Response.json({ scenarioVersion: 2 }, { headers: { ETag: '"2"' } })
      }
      if (init?.method === 'POST') throw Error('Must not create duplicate preset card')
      if (url.includes('?status=DRAFT'))
        return Response.json({
          content: [empty],
          page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
        })
      return Response.json({ ...empty, cards }, { headers: { ETag: '"1"' } })
    }),
  )
  open()
  await screen.findByText('저장 직원 1')
  expect(screen.getAllByTitle('금액 고치기')).toHaveLength(2)
  for (const button of screen.getAllByTitle('금액 고치기')) expect(button).toHaveTextContent('280')
  expect(screen.queryByText('card_saved_1')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '담기' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: /2장으로 시작/ }))
  await screen.findByRole('button', { name: /카드 배치하러 가기/ })
  await userEvent.click(screen.getByRole('button', { name: /이전/ }))
  await userEvent.click(await screen.findByRole('button', { name: /2장으로 시작/ }))
  await screen.findByRole('button', { name: /카드 배치하러 가기/ })
  expect(writes.map((w) => w.url.split('/').at(-1))).toEqual([
    'card_saved_1',
    'card_saved_2',
    'card_saved_1',
    'card_saved_2',
  ])
  expect(
    writes.every((w) => w.body.effects[0].value === 2800000 && w.body.status !== 'INACTIVE'),
  ).toBe(true)
})

it('previews the moved month without saving, then uploads it on 결과 보기 and starts the run (F-7 · F-10 · F-13)', async () => {
  let version = 1
  let card = {
    cardId: 'card_move',
    title: '광고 이동',
    kind: 'DECISION',
    actionType: 'ADVERTISING',
    status: 'READY',
    locked: false,
    scheduleMode: 'USER_SELECTED',
    executionMonths: ['2026-11'],
    allowedMonths: [],
    runDurationMonths: 1,
    effects: [],
  }
  const writes: any[] = []
  const previews: number[] = []
  const previewBodies: unknown[] = []
  let simulations = 0
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (init?.method === 'PATCH') {
        expect(new Headers(init.headers).get('If-Match')).toBe('"1"')
        const body = JSON.parse(String(init.body))
        writes.push(body)
        card = { ...card, ...body }
        version++
        return Response.json(
          { scenarioVersion: version },
          { headers: { ETag: '"' + version + '"' } },
        )
      }
      if (url.includes('/preview')) {
        const body = JSON.parse(String(init?.body))
        previews.push(body.scenarioVersion)
        previewBodies.push(body)
        return Response.json({
          resultKind: 'PREVIEW',
          previewStatus: 'READY',
          inputVersion: version,
          scenarioVersion: version,
          twinVersion: 3,
          monthly: Array.from({ length: 12 }, (_, i) => ({
            month: `${2026 + Math.floor((9 + i) / 12)}-${String(((9 + i) % 12) + 1).padStart(2, '0')}`,
            endingBalance: body.placements?.length ? 200000 : 100000,
            netCashFlow: 0,
          })),
        })
      }
      if (url.endsWith('/simulations')) simulations++
      if (url.includes('?status=DRAFT'))
        return Response.json({
          content: [empty],
          page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
        })
      return Response.json(
        { ...empty, cards: [card], scenarioVersion: version },
        { headers: { ETag: '"' + version + '"' } },
      )
    }),
  )
  open('sim-place')
  const first = await screen.findByRole('button', { name: /광고 이동 배치 1회차/ })
  await waitFor(() => expect(first).toBeEnabled())
  first.focus()
  await userEvent.keyboard('{ArrowRight}')
  // 옮긴 판은 저장하지 않고 그래프만 다시 계산한다 (CARD-08 placements)
  await waitFor(() =>
    expect(previewBodies).toContainEqual(
      expect.objectContaining({ placements: [{ cardId: 'card_move', executionMonth: '2026-12' }] }),
    ),
  )
  expect(writes).toHaveLength(0)
  await waitFor(() => expect(within(screen.getByRole('region', {name:'월별 예상 잔액 그래프 스크롤'})).getAllByText('20')).toHaveLength(12))
  await userEvent.click(screen.getByRole('button', { name: /결과 보기/ }))
  await userEvent.click(screen.getByRole('button', { name: '이 배치로 확정' }))
  // 올린 초안(버전 2)이 준비된 뒤 한 번 실행을 접수한다
  await waitFor(() => expect(simulations).toBe(1))
  // 후보·모드는 보내지 않고 시작 달과 잠금만 올린다
  expect(writes).toEqual([{ executionMonths: ['2026-12'], locked: true }])
  expect(previews).toContain(2)
})

it('keeps the unsaved second placement after a partial save and explicit reload', async () => {
  let version = 1
  let fail = true
  const cards = [1, 2].map((i) => ({
    cardId: 'partial_' + i,
    title: '광고 ' + i,
    kind: 'DECISION',
    actionType: 'ADVERTISING',
    status: 'READY',
    locked: false,
    scheduleMode: 'USER_SELECTED',
    executionMonths: ['2026-11'],
    allowedMonths: [],
    runDurationMonths: 1,
    effects: [],
  }))
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (init?.method === 'PATCH') {
        const index = url.endsWith('partial_1') ? 0 : 1
        if (index === 1 && fail)
          return Response.json({ code: 'TEMPORARY_FAILURE' }, { status: 503 })
        expect(new Headers(init.headers).get('If-Match')).toBe('"' + version + '"')
        cards[index] = { ...cards[index]!, ...JSON.parse(String(init.body)) }
        version++
        return Response.json(
          { scenarioVersion: version },
          { headers: { ETag: '"' + version + '"' } },
        )
      }
      if (url.includes('/preview'))
        return Response.json({
          resultKind: 'PREVIEW',
          previewStatus: 'READY',
          inputVersion: version,
          scenarioVersion: version,
          twinVersion: 3,
          monthly: Array.from({ length: 12 }, (_, i) => ({
            month: `${2026 + Math.floor((9 + i) / 12)}-${String(((9 + i) % 12) + 1).padStart(2, '0')}`,
            endingBalance: 100000,
            netCashFlow: 0,
          })),
        })
      if (url.includes('?status=DRAFT'))
        return Response.json({
          content: [empty],
          page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
        })
      return Response.json(
        { ...empty, cards, scenarioVersion: version },
        { headers: { ETag: '"' + version + '"' } },
      )
    }),
  )
  open('sim-place')
  for (const i of [1, 2]) {
    const target = await screen.findByRole('button', {
      name: new RegExp('광고 ' + i + ' 배치 1회차'),
    })
    await waitFor(() => expect(target).toBeEnabled())
    target.focus()
    await userEvent.keyboard('{ArrowRight}')
  }
  const confirmRun = async () => {
    await userEvent.click(screen.getByRole('button', { name: /결과 보기/ }))
    await userEvent.click(screen.getByRole('button', { name: '이 배치로 확정' }))
  }
  await confirmRun()
  await screen.findByText(/일부 카드가 먼저 저장/)
  fail = false
  await userEvent.click(screen.getByRole('button', { name: '저장된 초안 다시 확인' }))
  // 초안을 다시 불러와 화면을 새로 그려도 아직 올리지 않은 판이 남는다 (F-10)
  await waitFor(() =>
    expect(screen.getByRole('button', { name: /광고 2 배치 1회차/ })).toHaveAccessibleName(/2026-12/),
  )
  expect(screen.getByRole('button', { name: /광고 1 배치 1회차/ })).toHaveAccessibleName(/2026-12/)
  await confirmRun()
  await waitFor(() => expect(cards[1]!.executionMonths).toEqual(['2026-12']))
  expect(version).toBe(3)
})

it('restores saved candidates: all twelve months means delegated, fewer means chosen candidates', async () => {
  const all = [
    '2026-10', '2026-11', '2026-12', '2027-01', '2027-02', '2027-03',
    '2027-04', '2027-05', '2027-06', '2027-07', '2027-08', '2027-09',
  ]
  const card = (cardId: string, allowedMonths: string[]) => ({
    cardId,
    title: cardId,
    kind: 'DECISION',
    actionType: 'ADVERTISING',
    status: 'READY',
    locked: false,
    scheduleMode: 'AUTO_PLACED',
    executionMonths: [allowedMonths[0]],
    allowedMonths,
    runDurationMonths: 3,
    effects: [],
  })
  const cards = [card('chosen', ['2026-11', '2027-01']), card('delegated', all)]
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      if (String(input).includes('?status=DRAFT'))
        return Response.json({
          content: [empty],
          page: { number: 0, size: 1, totalElements: 1, totalPages: 1 },
        })
      return Response.json({ ...empty, cards }, { headers: { ETag: '"1"' } })
    }),
  )
  open('sim-when')
  const toggles = await screen.findAllByRole('button', { name: /알아서 정해주세요/ })
  expect(toggles.map((b) => b.getAttribute('aria-pressed'))).toEqual(['false', 'true'])
  expect(screen.getByRole('button', { name: '2026-11 시작' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getByRole('button', { name: '2027-01 시작' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getByRole('button', { name: '2026-12 시작' })).toHaveAttribute('aria-pressed', 'false')
  expect(screen.getAllByRole('button', { name: / 후보$/ })).toHaveLength(12)
})

it('reopens legacy repeated runs as preserved candidates before requesting a preview', async () => {
  const card = { cardId: 'legacy', title: '직원 채용', kind: 'DECISION', actionType: 'EMPLOYEE_HIRING',
    status: 'READY', locked: false, effects: [], scheduleMode: 'USER_SELECTED',
    executionMonths: ['2026-10', '2027-02'], allowedMonths: [], runDurationMonths: 5, missingFields: [] }
  const draft = { ...empty, cards: [card] }
  const fetcher = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('?status=DRAFT')) return Response.json({content:[draft],page:{totalElements:1,totalPages:1}})
    if (url.endsWith('/preview')) throw Error('legacy schedule must be confirmed first')
    return Response.json(draft,{headers:{ETag:'"1"'}})
  })
  vi.stubGlobal('fetch',fetcher)
  open('sim-place')
  expect(await screen.findByText('언제부터 몇 달 하실 건지 정해주세요')).toBeVisible()
  expect(screen.getByRole('button',{name:'2026-10 시작'})).toHaveAttribute('aria-pressed','true')
  expect(screen.getByRole('button',{name:'2027-02 시작'})).toHaveAttribute('aria-pressed','true')
  expect(fetcher.mock.calls.some(([url])=>String(url).endsWith('/preview'))).toBe(false)
})

it('automatically recovers preview and execution without adding recovery controls', async () => {
  const monthly = Array.from({length:12},(_,i)=>({month:`${2026+Math.floor((9+i)/12)}-${String((9+i)%12+1).padStart(2,'0')}`,endingBalance:12000,netCashFlow:0}))
  const baseline = {baseDate:'2026-10-01',monthly} as Baseline
  const old = {...empty,twinVersion:2}
  const frozen = vi.spyOn(twinApi,'baseline').mockResolvedValue({...baseline,twinVersion:2})
  const requests: any[] = []
  const writes: string[] = []
  const simulations: any[] = []
  vi.stubGlobal('fetch',vi.fn(async (input:RequestInfo|URL, init?:RequestInit)=>{
    const url=String(input)
    if(url.includes('?status=DRAFT')) return Response.json({content:[old],page:{totalElements:1,totalPages:1}})
    if(url.endsWith('/preview')) {
      const body=JSON.parse(String(init?.body));requests.push(body)
      if(body.twinVersion===2) return Response.json({code:'ENGINE_UNAVAILABLE',message:'old input',requestId:'qa'},{status:503})
      return Response.json({resultKind:'PREVIEW',previewStatus:'READY',inputVersion:1,scenarioVersion:1,twinVersion:3,monthly})
    }
    if(url.endsWith('/simulations')) {
      simulations.push(JSON.parse(String(init?.body)))
      return Response.json({jobId:'recovered',type:'SIMULATION',status:'QUEUED',scenarioVersion:1,twinVersion:3})
    }
    if(url.includes('/jobs/')) return Response.json({jobId:'recovered',type:'SIMULATION',status:'RUNNING',scenarioVersion:1,twinVersion:3})
    if(init?.method && init.method!=='GET') writes.push(url)
    return Response.json(old,{headers:{ETag:'"1"'}})
  }))
  try {
    open('sim-place',true,baseline)
    await waitFor(()=>expect(screen.getByRole('button',{name:/결과 보기/})).toBeEnabled())
    expect(requests.map(r=>r.twinVersion)).toEqual([2,3])
    expect(writes).toEqual([])
    await userEvent.click(screen.getByRole('button',{name:/결과 보기/}))
    await userEvent.click(screen.getByRole('button',{name:'이 배치로 확정'}))
    await waitFor(()=>expect(simulations).toEqual([{scenarioVersion:1,twinVersion:3,horizonMonths:12}]))
    expect(screen.queryByRole('button',{name:'카드 유지하고 최신 자료로 계산'})).not.toBeInTheDocument()
    expect(screen.queryByRole('button',{name:'시작 달·기간 수정'})).not.toBeInTheDocument()
  } finally { frozen.mockRestore() }
})

it.each(['ENGINE_UNAVAILABLE', 'TWIN_NOT_READY', 'SERVICE_UNAVAILABLE'])('finds the latest usable basis after %s even when the dashboard is pinned to the failed draft version', async (code) => {
  const monthly = Array.from({length:12},(_,i)=>({month:`${2026+Math.floor((9+i)/12)}-${String((9+i)%12+1).padStart(2,'0')}`,endingBalance:12000,netCashFlow:0}))
  const current = vi.spyOn(twinApi,'current').mockResolvedValue({twinVersion:6} as never)
  const baseline = vi.spyOn(twinApi,'baseline').mockResolvedValue({twinVersion:6,baseDate:'2026-10-01',monthly} as Baseline)
  const requests: number[] = []
  vi.stubGlobal('fetch',vi.fn(async (input:RequestInfo|URL, init?:RequestInit)=>{
    const url=String(input)
    if(url.includes('?status=DRAFT')) return Response.json({content:[empty],page:{totalElements:1,totalPages:1}})
    if(url.endsWith('/preview')) {
      const body=JSON.parse(String(init?.body));requests.push(body.twinVersion)
      if(body.twinVersion===3) return Response.json({code,message:'old input',requestId:'qa'},{status:503})
      return Response.json({resultKind:'PREVIEW',previewStatus:'READY',inputVersion:1,scenarioVersion:1,twinVersion:6,monthly})
    }
    return Response.json(empty,{headers:{ETag:'"1"'}})
  }))
  try {
    open('sim-place',false)
    await waitFor(()=>expect(requests).toEqual([3,6]))
    await waitFor(()=>expect(screen.getByRole('button',{name:/결과 보기/})).toBeEnabled())
    expect(current).toHaveBeenCalledTimes(1)
  } finally { current.mockRestore(); baseline.mockRestore() }
})
