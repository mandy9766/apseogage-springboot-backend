import { cleanup, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { LiveScenarioEditor } from '../LiveScenarioEditor'
const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const months = Array.from(
  { length: 12 },
  (_, i) => `${2026 + Math.floor((8 + i) / 12)}-${String(((8 + i) % 12) + 1).padStart(2, '0')}`,
)
const policy = {
  profileType: 'KEEP_RESERVE',
  reserveRatio: 0.3,
  basis: 'BASELINE_REVENUE',
  targetMetric: 'MONTH_END_CASH_BALANCE',
  policyVersion: 'V6_20260908',
}
const source = {
  scenarioVersion: 1,
  twinVersion: 3,
  engineVersion: 'engine-v1',
  policyVersion: policy.policyVersion,
}
const card = {
  cardId: 'card_1',
  title: '광고',
  kind: 'DECISION',
  actionType: 'ADVERTISING',
  status: 'READY',
  locked: false,
  scheduleMode: 'AUTO_PLACED',
  executionMonths: [months[0]],
  allowedMonths: months,
  runDurationMonths: 1,
  effects: [],
}
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  sessionStorage.clear()
  localStorage.clear()
})
it('searches once on entry, puts the draft type 1등 on the board, and switches types without searching or saving (F-1 · F-4 · F-5)', async () => {
  const writes: unknown[] = []
  const previewBodies: unknown[] = []
  let searches = 0
  const move = (month: string) => [
    { cardId: 'card_1', scheduleMode: 'AUTO_PLACED', executionMonths: [month], allowedMonths: months, runDurationMonths: 1 },
  ]
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    if (url.endsWith('/operating-profile')) {
      searches++
      return Response.json({ optimizationId: 'opt_1' })
    }
    if (url.includes('/optimizations/'))
      return Response.json({
        optimizationId: 'opt_1',
        scenarioId: 'scn_1',
        scenarioVersion: 1,
        twinVersion: 3,
        resultState: 'OPTIMAL',
        feasible: true,
        plans: [
          { planId: 'k1', perspective: 'KEEP_RESERVE', approval: { source, operatingPolicy: policy, moves: move(months[1]!) } },
          { planId: 'm1', perspective: 'MAX_REVENUE', approval: { source, operatingPolicy: { ...policy, profileType: 'MAX_REVENUE' }, moves: move(months[4]!) } },
        ],
      })
    if (init?.method === 'PATCH' || url.endsWith('/timeline')) {
      writes.push(url)
      return Response.json({})
    }
    if (url.endsWith('/preview')) {
      previewBodies.push(JSON.parse(String(init?.body)))
      return Response.json({
        resultKind: 'PREVIEW',
        previewStatus: 'READY',
        inputVersion: 1,
        scenarioVersion: 1,
        twinVersion: 3,
        monthly: months.map((month) => ({ month, endingBalance: 12000, netCashFlow: 1000 })),
      })
    }
    if (url.includes('?status=DRAFT'))
      return Response.json({
        content: [{ scenarioId: 'scn_1' }],
        page: { totalElements: 1, totalPages: 1 },
      })
    return Response.json(
      {
        scenarioId: 'scn_1',
        name: '계획',
        status: 'DRAFT',
        scenarioVersion: 1,
        twinVersion: 3,
        horizonMonths: 12,
        cards: [card],
        operatingPolicy: policy,
      },
      { headers: { ETag: '"1"' } },
    )
  })
  vi.stubGlobal('fetch', fetch)
  renderPrototype(
    <LiveScenarioEditor
      view="sim-place"
      onGo={vi.fn()}
      scope={scope}
      twinVersion={3}
      months={months}
    />,
  )
  expect(await screen.findByRole('button', { name: /광고 배치 1회차 · 2026-10/ })).toBeVisible()
  expect(searches).toBe(1)
  await userEvent.click(screen.getByRole('button', { name: /1년 매출이 가장 많아지게/ }))
  expect(screen.getByRole('button', { name: /광고 배치 1회차 · 2027-01/ })).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: /기준 순현금흐름의 30%를 최대한 남기게/ }))
  expect(screen.getByRole('button', { name: /광고 배치 1회차 · 2026-10/ })).toBeVisible()
  // 유형을 오가도 다시 탐색하거나 저장하지 않는다 — 그래프만 저장 안 한 판으로 다시 그린다
  await waitFor(() =>
    expect(previewBodies).toContainEqual(
      expect.objectContaining({ placements: [{ cardId: 'card_1', executionMonth: months[1] }] }),
    ),
  )
  expect(searches).toBe(1)
  expect(writes).toEqual([])
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})
it('allows explicit auto delegation over all months while keeping the chosen candidates for undo', async () => {
  const { prototypeWindow } = await import('@/shared/lib/prototype-runtime')
  const next = vi.fn()
  renderPrototype(
    <prototypeWindow.SimWhen
      picked={['card_1']}
      plans={{ card_1: { starts: [0, 2], len: 1 } }}
      liveMonths={months}
      cardLabels={{ card_1: '광고' }}
      onNext={next}
    />,
  )
  await userEvent.click(screen.getByRole('button', { name: '알아서 정해주세요' }))
  // BR-047 — 맡기면 12개월 전부가 후보라 달을 따로 고르지 않는다.
  expect(screen.getByRole('button', { name: '2026-10 후보' })).toBeDisabled()
  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  expect(next).toHaveBeenCalledWith(
    expect.anything(),
    { card_1: true },
    { card_1: { starts: [0, 2], len: 1 } },
  )
})

it('can unlock a manually dated card and search without returning to the schedule page', async () => {
  let version = 1
  let currentCard = {...card,locked:true,scheduleMode:'USER_SELECTED',allowedMonths:[] as string[]}
  const patches: unknown[] = []
  let searches = 0
  vi.stubGlobal('fetch',vi.fn(async(input:RequestInfo|URL,init?:RequestInit)=>{
    const url=String(input)
    if(init?.method==='PATCH') {
      const body=JSON.parse(String(init.body)); patches.push(body)
      currentCard={...currentCard,...body}; version++
      return Response.json({scenarioVersion:version},{headers:{ETag:`"${version}"`}})
    }
    if(url.endsWith('/preview')) return Response.json({resultKind:'PREVIEW',previewStatus:'READY',inputVersion:version,scenarioVersion:version,twinVersion:3,monthly:months.map(month=>({month,endingBalance:12000,netCashFlow:1000}))})
    if(url.endsWith('/operating-profile')) { searches++; return Response.json({optimizationId:'opt_unlock'}) }
    if(url.includes('/optimizations/')) return Response.json({optimizationId:'opt_unlock',scenarioId:'scn_1',scenarioVersion:version,twinVersion:3,resultState:'OPTIMAL',feasible:true,plans:[{
      planId:'k1',perspective:'KEEP_RESERVE',approval:{source:{...source,scenarioVersion:version},operatingPolicy:policy,moves:[{cardId:'card_1',scheduleMode:'AUTO_PLACED',executionMonths:[months[2]],allowedMonths:months,runDurationMonths:1}]}
    }]})
    if(url.includes('?status=DRAFT')) return Response.json({content:[{scenarioId:'scn_1'}],page:{totalElements:1,totalPages:1}})
    return Response.json({scenarioId:'scn_1',name:'계획',status:'DRAFT',scenarioVersion:version,twinVersion:3,horizonMonths:12,cards:[currentCard],operatingPolicy:policy},{headers:{ETag:`"${version}"`}})
  }))
  renderPrototype(<LiveScenarioEditor view="sim-place" onGo={vi.fn()} scope={scope} twinVersion={3} months={months}/>)
  const unlock=await screen.findByRole('button',{name:'광고 고정 해제'})
  await userEvent.click(unlock)
  const search=screen.getByRole('button',{name:'다시 최적 경우의수 찾기'})
  expect(search).toBeEnabled()
  await userEvent.click(search)
  await waitFor(()=>expect(searches).toBe(1))
  expect(patches).toEqual([{scheduleMode:'AUTO_PLACED',allowedMonths:months,executionMonths:[months[0]],locked:false}])
  expect(await screen.findByRole('button',{name:/광고 배치 1회차 · 2026-11/})).toBeVisible()
  expect(screen.getByRole('button',{name:/지키기형.*적용/})).toBeEnabled()
})
