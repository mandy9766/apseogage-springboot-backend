import { useState } from 'react'
import { cleanup, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { useSession } from '@/features/auth'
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
afterEach(() => {
  cleanup()
  sessionStorage.clear()
  localStorage.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
})
function open(initialView = 'sim-pick', simulationReady = true) {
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
    return (
      <LiveScenarioEditor
        scope={scope}
        simulationReady={simulationReady}
        twinVersion={3}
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
    )
  }
  return renderPrototype(<Harness />)
}
it('keeps a saved cash butterfly effect untouched when a rate is applied, and restores the rate', async () => {
  let version = 1
  const expense = {effectId:'e_expense',effectRole:'BUTTERFLY',effectType:'ONE_TIME_EXPENSE',enabled:true,inputMode:'DIRECT',value:120000,valueUnit:'KRW',direction:'INCREASE',rateBasis:null,periodAnchor:'FIRST_EXECUTION',startOffsetMonths:0,durationMonths:1,recurrence:'NONE',confirmedByUser:false,paymentTerms:null}
  let card = {cardId:'c_expense',title:'추가 지출',kind:'DECISION',actionType:'ADVERTISING',status:'INCOMPLETE',locked:false,scheduleMode:'USER_SELECTED',executionMonths:['2026-10'],allowedMonths:[],runDurationMonths:1,effects:[expense] as Record<string,unknown>[]}
  const writes: Record<string,unknown>[] = []
  vi.stubGlobal('fetch',vi.fn(async(input:RequestInfo|URL,init?:RequestInit)=>{
    const url=String(input)
    if(url.includes('/preview'))return Response.json({code:'INCOMPLETE_CARD_EXISTS'},{status:422})
    if(init?.method==='PATCH') {
      expect(new Headers(init.headers).get('If-Match')).toBe('"1"')
      const body=JSON.parse(String(init.body));writes.push(body);card={...card,...body};version++
      return Response.json({scenarioVersion:version},{headers:{ETag:'"'+version+'"'}})
    }
    if(url.includes('?status=DRAFT'))return Response.json({content:[empty],page:{number:0,size:1,totalElements:1,totalPages:1}})
    return Response.json({...empty,cards:[card],scenarioVersion:version},{headers:{ETag:'"'+version+'"'}})
  }))
  const user=userEvent.setup()
  open('sim-place')
  await user.click(await screen.findByRole('button',{name:'추가 지출 효과 편집'}))
  expect(screen.getByText('다른 나비효과 1개는 그대로 유지돼요.')).toBeInTheDocument()
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'),'15')
  await user.click(screen.getByRole('button',{name:'시뮬레이션에 적용하기'}))
  await waitFor(()=>expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(writes).toEqual([{effects:[expense,expect.objectContaining({effectType:'REVENUE_RATE_CHANGE',value:0.15,confirmedByUser:true})]}])
  await user.click(screen.getByRole('button',{name:'추가 지출 효과 편집'}))
  expect(screen.getByLabelText('매출 효과 비율 (%)')).toHaveValue('15')
})
it('saves and restores live butterfly effects through CARD-03 even when preview is unavailable', async () => {
  let version=1
  let card={cardId:'c_effect',title:'광고 효과',kind:'DECISION',actionType:'ADVERTISING',status:'READY',locked:false,scheduleMode:'USER_SELECTED',executionMonths:['2026-10'],allowedMonths:[],runDurationMonths:1,effects:[{effectId:'e_saved',effectRole:'BUTTERFLY',effectType:'REVENUE_RATE_CHANGE',enabled:true,inputMode:'DIRECT',value:0.1,valueUnit:'RATE',direction:'INCREASE',rateBasis:'BASELINE_REVENUE',periodAnchor:'FIRST_EXECUTION',startOffsetMonths:0,durationMonths:2,confirmedByUser:true}]}
  const writes:any[]=[]
  vi.stubGlobal('fetch',vi.fn(async(input:RequestInfo|URL,init?:RequestInit)=>{
    const url=String(input)
    if(url.includes('/preview'))return Response.json({code:'INCOMPLETE_CARD_EXISTS'},{status:422})
    if(init?.method==='PATCH') {
      expect(new Headers(init.headers).get('If-Match')).toBe('"1"')
      const body=JSON.parse(String(init.body));writes.push(body);card={...card,...body};version++
      return Response.json({scenarioVersion:version},{headers:{ETag:'"'+version+'"'}})
    }
    if(url.includes('?status=DRAFT'))return Response.json({content:[empty],page:{number:0,size:1,totalElements:1,totalPages:1}})
    return Response.json({...empty,cards:[card],scenarioVersion:version},{headers:{ETag:'"'+version+'"'}})
  }))
  open('sim-place')
  await userEvent.click(await screen.findByRole('button',{name:'광고 효과 효과 편집'}))
  const value=screen.getByLabelText('매출 효과 비율 (%)')
  await userEvent.clear(value);await userEvent.type(value,'12')
  await userEvent.click(screen.getByRole('button',{name:'시뮬레이션에 적용하기'}))
  await waitFor(()=>expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(writes[0].effects[0]).toMatchObject({effectId:'e_saved',value:0.12,durationMonths:2})
  await userEvent.click(screen.getByRole('button',{name:'광고 효과 효과 편집'}))
  expect(screen.getByLabelText('매출 효과 비율 (%)')).toHaveValue('12')
})
