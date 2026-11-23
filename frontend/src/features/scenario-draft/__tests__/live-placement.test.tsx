import { cleanup, fireEvent, screen, within } from '@testing-library/react'
import { useState } from 'react'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import userEvent from '@testing-library/user-event'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
const monthly = Array.from({ length: 12 }, (_, i) => ({
  month: `${2026 + Math.floor((8 + i) / 12)}-${String(((8 + i) % 12) + 1).padStart(2, '0')}`,
  endingBalance: 1234500 + i * 10000,
  netCashFlow: 10000,
}))
afterEach(() => { cleanup(); vi.restoreAllMocks() })
it('keeps the placement scaffold without inventing a schedule or balance when preview is unavailable', async () => {
  const edit = vi.fn()
  const save = vi.fn()
  const recommend = vi.fn()
  renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{}} plans={{card_live:{starts:[],len:1}}}
    live={{monthly:[],months:monthly.map(row=>row.month),previewReady:false,scheduleReady:false,
      labels:{card_live:'확인할 광고'},locks:{},onSave:save,onRecommend:recommend,onEditEffects:edit}} />)
  expect(screen.getByText('달마다 통장에 남는 돈')).toBeVisible()
  expect(screen.getByText('아직 예상 잔액을 표시할 수 없어요')).toBeVisible()
  expect(screen.getByText('1년 배치')).toBeVisible()
  expect(screen.getByText('실행 월을 정해주세요')).toBeVisible()
  expect(screen.queryByRole('button',{name:/확인할 광고 배치/})).not.toBeInTheDocument()
  expect(screen.queryByText('월별 금액 표 보기')).not.toBeInTheDocument()
  expect(screen.getByRole('button',{name:/결과 보기/})).toBeDisabled()
  expect(screen.getByRole('button',{name:'지금 배치 저장'})).toBeDisabled()
  // 추천이 없으면 유형 버튼은 막혀 있다 (Spec 2026-09-25 F-5)
  expect(screen.getByRole('button',{name:/지키기형.*적용/})).toBeDisabled()
  await userEvent.click(screen.getByRole('button',{name:'확인할 광고 효과 편집'}))
  expect(edit).toHaveBeenCalledWith('card_live', expect.objectContaining({span:{}}))
  expect(save).not.toHaveBeenCalled()
  expect(recommend).not.toHaveBeenCalled()
})
it('shows the arriving preview in the existing placement scaffold', async () => {
  function Harness() {
    const [ready,setReady] = useState(false)
    return <><button onClick={()=>setReady(true)}>계산 응답 도착</button>
      <prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,2]}} plans={{card_live:{starts:[1],len:2}}}
        live={{monthly:ready ? monthly : [],months:monthly.map(row=>row.month),previewReady:ready,scheduleReady:true,
          labels:{card_live:'확인할 광고'},locks:{}}} /></>
  }
  renderPrototype(<Harness />)
  expect(screen.getByText('아직 예상 잔액을 표시할 수 없어요')).toBeVisible()
  await userEvent.click(screen.getByRole('button',{name:'계산 응답 도착'}))
  expect(screen.queryByText('아직 예상 잔액을 표시할 수 없어요')).not.toBeInTheDocument()
  expect(within(screen.getByRole('region',{name:'월별 예상 잔액 그래프 스크롤'})).getByText('123')).toBeVisible()
  // 월별 금액 표는 배치 화면에서 뺐다
  expect(screen.queryByText('월별 금액 표 보기')).not.toBeInTheDocument()
})
it('moves and locks a live card without a server save, then hands the board to 결과 보기 (F-6 · F-10 · F-13)', async () => {
  const confirm = vi.fn(), versions = vi.fn()
  renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,2]}}
    plans={{card_live:{starts:[1],len:2}}} live={{monthly,goals:monthly.map(m=>({month:m.month,targetBalance:0})),labels:{card_live:'광고'},locks:{},onConfirm:confirm,onVersions:versions}}
    onNext={vi.fn()} />)
  const first = screen.getByRole('button', {name:/광고 배치 1회차/})
  first.focus()
  await userEvent.keyboard('{ArrowRight}')
  // 옮긴 카드는 자동으로 고정된다
  expect(screen.getByRole('button', {name:/광고 배치 1회차/})).toHaveAccessibleName(/2026-11–2026-12 · 고정/)
  expect(screen.getByRole('button', {name:'광고 고정 해제'})).toHaveAttribute('aria-pressed','true')
  expect(screen.getByText(/아직 초안에 올리지 않은 배치예요/)).toBeVisible()
  // 저장하지 않아도 결과를 볼 수 있다 — 확정하면 지금 판을 넘긴다
  await userEvent.click(screen.getByRole('button',{name:/결과 보기/}))
  await userEvent.click(screen.getByRole('button',{name:'이 배치로 확정'}))
  expect(confirm).toHaveBeenCalledWith({span:{card_live:[2,3]},locks:{card_live:true}})
  // 지금 배치 저장은 서버가 아니라 버전 칩이다 (F-11)
  await userEvent.click(screen.getByRole('button',{name:'지금 배치 저장'}))
  expect(screen.getByRole('button',{name:'버전 1'})).toBeVisible()
  expect(screen.getByText('저장한 배치는 이 브라우저에만 보관돼요.')).toBeVisible()
  await userEvent.click(screen.getByRole('button',{name:'지금 배치 저장'}))
  expect(screen.queryByRole('button',{name:'버전 2'})).not.toBeInTheDocument()
  expect(versions).toHaveBeenLastCalledWith([expect.objectContaining({id:1,layout:{span:{card_live:[2,3]},locks:{card_live:true}}})])
  // 되돌리기·다시 실행은 배치 화면에서 뺐다 — 카드를 누르면 고정이 풀린다
  expect(screen.queryByRole('button',{name:'되돌리기'})).not.toBeInTheDocument()
  expect(screen.queryByRole('button',{name:'다시 실행'})).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', {name:/광고 배치 1회차/}))
  expect(screen.getByRole('button', {name:/광고 배치 1회차/})).toHaveAccessibleName(/2026-11–2026-12$/)
  expect(screen.getByRole('button', {name:'광고 고정'})).toHaveAttribute('aria-pressed','false')
})
it('counts goal months from the engine shortfall, not month-end balance vs target (BR-046)', async () => {
  // 월말 잔액(123만원대)은 목표(1만원)보다 늘 크다 — 잔액과 비교하면 "12개월 모두 지킴"이 된다.
  // 엔진은 그 달 순현금흐름으로 판정해 5개월을 미달로 냈다. 결과 화면의 shortfallMonthCount 와 같은 값이어야 한다.
  const goals = monthly.map((m, i) => ({ month: m.month, targetBalance: 10000, shortfall: i < 5 ? 7000 : 0 }))
  renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,2]}} plans={{card_live:{starts:[1],len:2}}}
    pct={30} live={{monthly,goals,labels:{card_live:'광고'},locks:{},onConfirm:vi.fn()}} onNext={vi.fn()} />)
  expect(screen.getByRole('button',{name:/순현금흐름의 30%를 최대한 남기게/})).toBeInTheDocument()
  expect(screen.queryByText(/매출의 30%/)).not.toBeInTheDocument()
  // 목표 비교는 현금 유보 탭이 맡는다 — 잔액 탭의 빨강은 마이너스만 뜻한다 (Spec 2026-09-27 balance-tab-without-goal-line).
  expect(screen.getByText('마이너스가 되면 빨갛게 표시돼요.')).toBeVisible()
  await userEvent.click(screen.getByRole('button',{name:/결과 보기/}))
  const dialog = screen.getByRole('dialog',{name:'이 배치로 결과를 볼까요?'})
  expect(within(dialog).getByText('기준 순현금흐름의 30% 남기기')).toBeVisible()
  expect(within(dialog).getByText('목표 미달 5개월')).toBeVisible()
  expect(within(dialog).queryByText('12개월 모두 지킴')).not.toBeInTheDocument()
  // 가장 적은 잔액의 달도 YYYY-MM 이 아니라 화면 표기로 보인다
  expect(within(dialog).getByText('+123만원 · 2026년 9월')).toBeVisible()
  expect(within(dialog).queryByText(/2026-09/)).not.toBeInTheDocument()
})
it('keeps the live balance tab free of goal lines; only a negative balance is red and the shortfall lives in the reserve tab', () => {
  // 목표선은 현금 유보 탭과 겹친다 — 잔액 탭에서는 그리지 않는다 (Spec 2026-09-27 balance-tab-without-goal-line).
  const rows = monthly.map((row, i) => ({...row, endingBalance: i === 0 ? 1_000_000 : i === 1 ? -50_000 : 2_000_000, netCashFlow: i === 0 ? -100_000 : 200_000}))
  const goals = rows.map((row, i) => ({month:row.month,targetBalance:100_000,shortfall:i === 0 ? 200_000 : 0}))
  renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[0,0]}} plans={{card_live:{starts:[0],len:1}}}
    live={{monthly:rows,goals,labels:{card_live:'광고'},locks:{}}} />)
  expect(screen.queryByTitle(/목표 잔액/)).not.toBeInTheDocument()
  expect(screen.getByRole('img',{name:'2026년 9월 · 예상 잔액 1,000,000원 · 잔액 유지'})).not.toHaveStyle({background:'#D92D20'})
  expect(screen.getByRole('img',{name:'10월 · 예상 잔액 -50,000원 · 마이너스 잔액'})).toHaveStyle({background:'#D92D20'})
  fireEvent.click(screen.getByRole('tab',{name:'현금 유보'}))
  expect(screen.getByText('목표 −20만')).toBeVisible()
})
it('the offline prototype board still draws its goal lines on the balance axis', () => {
  renderPrototype(<prototypeWindow.SimPlace picked={['직원 채용']} />)
  expect(screen.getByText('점선은 그 달에 남기려는 돈이에요.')).toBeVisible()
  expect(screen.getAllByTitle(/목표 잔액/).length).toBe(12)
})
it('explains negative balances in max revenue mode without drawing reserve target lines', () => {
  const rows = monthly.map((row,i)=>({...row,endingBalance:i===0?-100_000:1_000_000}))
  renderPrototype(<prototypeWindow.SimPlace type="MAX_REVENUE" picked={['card_live']} spans={{card_live:[0,0]}}
    live={{monthly:rows,labels:{card_live:'광고'},locks:{}}} />)
  expect(screen.getByText('마이너스가 되면 빨갛게 표시돼요.')).toBeVisible()
  expect(screen.getByRole('img',{name:'2026년 9월 · 예상 잔액 -100,000원 · 마이너스 잔액'})).toHaveStyle({background:'#D92D20'})
  expect(screen.queryByTitle(/목표 잔액/)).not.toBeInTheDocument()
})
it('reports all months kept when the engine finds no shortfall, even if the target exceeds the month-end balance', async () => {
  const goals = monthly.map((m) => ({ month: m.month, targetBalance: 99_000_000, shortfall: 0 }))
  renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,2]}} plans={{card_live:{starts:[1],len:2}}}
    pct={30} live={{monthly,goals,labels:{card_live:'광고'},locks:{},onConfirm:vi.fn()}} onNext={vi.fn()} />)
  await userEvent.click(screen.getByRole('button',{name:/결과 보기/}))
  const dialog = screen.getByRole('dialog',{name:'이 배치로 결과를 볼까요?'})
  expect(within(dialog).getByText('12개월 모두 지킴')).toBeVisible()
})
it('retains original placement controls with actual money/months and disables edits while calculating', () => {
  renderPrototype(
    <prototypeWindow.SimPlace
      picked={['card_live']}
      spans={{ card_live: [1, 2] }}
      plans={{ card_live: { starts: [1], len: 2 } }}
      live={{
        monthly,
        goals: monthly.map((m) => ({ month: m.month, targetBalance: 1100000 })),
        labels: { card_live: '저장된 직원 채용' },
        locks: { card_live: true },
        busy: true,
      }}
      onNext={vi.fn()}
    />,
  )
  expect(screen.getByText('AI 추천 배치')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '지금 배치 저장' })).toBeDisabled()
  expect(screen.getByRole('button', { name: /저장된 직원 채용 배치/ })).toBeDisabled()
  expect(screen.getByRole('button', { name: /저장된 직원 채용 배치/ })).not.toHaveAttribute('draggable')
  expect(within(screen.getByRole('region',{name:'월별 예상 잔액 그래프 스크롤'})).getByText('2026년 9월')).toBeInTheDocument()
  expect(within(screen.getByRole('region',{name:'월별 예상 잔액 그래프 스크롤'})).getAllByText('123').length).toBeGreaterThan(0)
  expect(screen.queryByText(/화면 확인용 예시예요/)).not.toBeInTheDocument()
  expect(screen.getAllByText(/계산하는 동안에는 바꿀 수 없어요/).length).toBeGreaterThan(0)
})

it('combined 300/301 hands the unsaved board to the effect editor so it is uploaded first', async () => {
  const edit=vi.fn()
  renderPrototype(<prototypeWindow.SimPlace picked={['combined']} spans={{combined:[1,1]}} plans={{combined:{starts:[1],len:1}}}
    live={{monthly,labels:{combined:'동시 광고'},locks:{},onEditEffects:edit}} onNext={vi.fn()} />)
  await userEvent.click(screen.getByRole('button',{name:/^동시 광고2026/}))
  expect(edit).toHaveBeenLastCalledWith('combined',{span:{combined:[1,1]},locks:{}})
  const target=screen.getByRole('button',{name:/동시 광고 배치 1회차/});target.focus();await userEvent.keyboard('{ArrowRight}')
  await userEvent.click(screen.getByRole('button',{name:/^동시 광고2026/}))
  expect(edit).toHaveBeenLastCalledWith('combined',{span:{combined:[2,2]},locks:{combined:true}})
})

const recLive = (extra: Record<string, unknown> = {}) => ({
  monthly, labels:{card_live:'광고'}, locks:{}, candidates:{card_live:[1,3,5]},
  recs:{KEEP_RESERVE:{span:{card_live:[3,3]},locks:{}}, MAX_REVENUE:{span:{card_live:[5,5]},locks:{}}},
  recReasons:{KEEP_RESERVE:null, MAX_REVENUE:null}, recStamp:null, recBasis:'', recType:'KEEP_RESERVE',
  lockSignature:(l: {span: Record<string,[number,number]>, locks: Record<string,boolean>}) => Object.keys(l.locks).filter(k=>l.locks[k]).sort().map(k=>k+':'+l.span[k]?.[0]).join('|'),
  ...extra,
})
it('applies each stored 1등 instantly, marks it stale after a move, and enables 다시 찾기 (F-5 · F-8)', async () => {
 const research=vi.fn(), onRecType=vi.fn()
 // 한 장을 옮겨 잠가도 다른 맡긴 카드가 남아야 다시 찾을 것이 있다
 renderPrototype(<prototypeWindow.SimPlace picked={['card_live','other']} spans={{card_live:[1,1],other:[0,0]}}
 plans={{card_live:{starts:[1],len:1},other:{starts:[0],len:1}}}
 live={recLive({onResearch:research,onRecType,labels:{card_live:'광고',other:'장비'},candidates:{card_live:[1,3,5],other:[0,2]}})} />)
 const again = screen.getByRole('button',{name:'다시 최적 경우의수 찾기'})
 expect(again).toBeDisabled()
 expect(screen.getByText(/카드를 옮기거나 고정을 바꾸면 다시 찾을 수 있어요/)).toBeVisible()
 await userEvent.click(screen.getByRole('button',{name:/1년 매출이 가장 많아지게/}))
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2027-02–2027-02$/)
 expect(screen.getByRole('button',{name:/1년 매출이 가장 많아지게/})).toHaveAttribute('aria-pressed','true')
 expect(onRecType).toHaveBeenCalledWith('MAX_REVENUE')
 await userEvent.click(screen.getByRole('button',{name:/기준 순현금흐름의 30%를 최대한 남기게/}))
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2026-12–2026-12$/)
 expect(screen.queryByText('이전 조건 추천')).not.toBeInTheDocument()
 const card=screen.getByRole('button',{name:/광고 배치 1회차/});card.focus();await userEvent.keyboard('{ArrowRight}')
 expect(screen.getAllByText('이전 조건 추천')).toHaveLength(2)
 expect(again).toBeEnabled()
 await userEvent.click(again)
 expect(research).toHaveBeenCalledWith({span:{card_live:[4,4],other:[0,0]},locks:{card_live:true}})
 // 유형 버튼을 다시 누르면 옮긴 자리와 자동 잠금이 사라진다
 await userEvent.click(screen.getByRole('button',{name:/1년 매출이 가장 많아지게/}))
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2027-02–2027-02$/)
 expect(again).toBeDisabled()
})
it('puts the chosen type 1등 on the board when a new search result arrives, but not on a plain redraw (F-4)', async () => {
 function Harness() {
   const [stamp, setStamp] = useState('opt_1')
   return <><button onClick={() => setStamp('opt_2')}>새 탐색 도착</button>
     <prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,1]}} plans={{card_live:{starts:[1],len:1}}}
       live={recLive({recStamp:stamp, recType:'MAX_REVENUE'})} /></>
 }
 renderPrototype(<Harness />)
 // 이미 받아 둔 결과로 다시 그렸을 뿐이면 판을 바꾸지 않는다
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2026-10–2026-10$/)
 await userEvent.click(screen.getByRole('button',{name:'새 탐색 도착'}))
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2027-02–2027-02$/)
})
it('explains why the type buttons and 다시 찾기 are blocked, in text (F-14)', () => {
 renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,1]}} plans={{card_live:{starts:[1],len:1}}}
 live={recLive({recs:{KEEP_RESERVE:null,MAX_REVENUE:null}, recBasis:null, locks:{card_live:true},
   recReasons:{KEEP_RESERVE:'조건을 모두 지키는 배치를 찾지 못했어요.', MAX_REVENUE:'매출 자료가 없어 최고 매출형 추천을 만들 수 없어요.'}})} />)
 expect(screen.getByRole('button',{name:/지키기형/})).toBeDisabled()
 expect(screen.getByRole('button',{name:/최고 매출형/})).toBeDisabled()
 expect(screen.getByRole('button',{name:'다시 최적 경우의수 찾기'})).toBeDisabled()
 expect(screen.getByText(/모든 카드가 고정돼 있어요.*조건을 모두 지키는 배치를 찾지 못했어요.*매출 자료가 없어/)).toBeVisible()
})
it('returns a card locked outside its candidates to the nearest one, earlier on a tie (BR-041)', async () => {
 renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[4,4]}} plans={{card_live:{starts:[4],len:1}}}
 live={recLive({locks:{card_live:true}, candidates:{card_live:[1,3,5]}})} />)
 await userEvent.click(screen.getByRole('button',{name:'광고 고정 해제'}))
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2026-12–2026-12$/)
 expect(screen.getByText('광고 카드가 후보 달(2026-12)로 돌아왔어요.')).toBeVisible()
})
it('shows the search popup with its progress and cancel while a search runs (F-2)', async () => {
 const cancel=vi.fn()
 renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,1]}} plans={{card_live:{starts:[1],len:1}}}
 live={recLive({busy:true, searching:{message:'후보 3개 평가 중 / 12개', onCancel:cancel}})} />)
 const dialog = screen.getByRole('dialog',{name:'최적 배치 계산'})
 expect(within(dialog).getByText('최적 배치를 찾고 있어요')).toBeVisible()
 expect(within(dialog).getByText('후보 3개 평가 중 / 12개')).toBeVisible()
 await userEvent.click(within(dialog).getByRole('button',{name:'추천 계산 취소'}))
 expect(cancel).toHaveBeenCalled()
})
it('restores stored versions as chips and shows the storage note (F-11)', async () => {
 renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{card_live:[1,1]}} plans={{card_live:{starts:[1],len:1}}}
 live={recLive({versions:[{id:4,basis:'s',layout:{span:{card_live:[6,6]},locks:{card_live:true}}}], versionsNote:'카드 조건이 바뀌어 버전 1개를 지웠어요.'})} />)
 await userEvent.click(screen.getByRole('button',{name:'버전 4'}))
 expect(screen.getByRole('button',{name:/광고 배치 1회차/})).toHaveAccessibleName(/2027-03–2027-03 · 고정/)
 expect(screen.getByText('카드 조건이 바뀌어 버전 1개를 지웠어요.')).toBeVisible()
 await userEvent.click(screen.getByRole('button',{name:'지금 배치 저장'}))
 expect(screen.queryByRole('button',{name:'버전 5'})).not.toBeInTheDocument()
})

it('allows moving and keeping versions of scheduled cards before a calculated forecast exists', async () => {
  renderPrototype(<prototypeWindow.SimPlace picked={['draft']} spans={{draft:[1,2]}}
    plans={{draft:{starts:[1],len:2}}} live={{monthly:[],months:monthly.map(m=>m.month),previewReady:false,scheduleReady:true,
      labels:{draft:'광고 초안'},locks:{}}} />)
  const card=screen.getByRole('button',{name:/광고 초안 배치 1회차/})
  expect(card).toBeEnabled()
  card.focus()
  await userEvent.keyboard('{ArrowRight}')
  await userEvent.click(screen.getByRole('button',{name:'지금 배치 저장'}))
  expect(screen.getByRole('button',{name:'버전 1'})).toBeVisible()
  expect(screen.queryByText('월별 금액 표 보기')).not.toBeInTheDocument()
})

/* Spec docs/specs/2026-09-25-live-placement-pointer-drag-and-lanes.md — pointer 드래그 · 카드별 줄 · 표시 정리.
   jsdom 은 레이아웃이 없으므로 레인 폭을 stub 한다 (1200px → 한 칸 100px). */
const laneWidth = (width: number) =>
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({
    width, height: 30, top: 0, left: 0, right: width, bottom: 30, x: 0, y: 0, toJSON: () => ({}),
  } as DOMRect)
const pointerDrag = (el: HTMLElement, from: number, to: number) => {
  fireEvent.pointerDown(el, { button: 0, pointerId: 1, clientX: from })
  fireEvent.pointerMove(el, { pointerId: 1, clientX: to })
  fireEvent.pointerUp(el, { pointerId: 1, clientX: to })
}
function ThreeCards({ edit = vi.fn(), live = {} }: { edit?: () => void; live?: Record<string, unknown> }) {
  return <prototypeWindow.SimPlace picked={['a', 'b', 'c']} spans={{ a: [0, 0], b: [4, 4], c: [5, 8] }}
    plans={{ a: { starts: [0], len: 1 }, b: { starts: [4], len: 1 }, c: { starts: [5], len: 4 } }}
    live={{ monthly, labels: { a: '커피', b: '인테리어', c: '직원' }, locks: {}, onSave: vi.fn(), onEditEffects: edit, ...live }} />
}
const card = (name: string) => screen.getByRole('button', { name: new RegExp(name + ' 배치 1회차') })

it('moves a live card by pointer drag once, and a click on it then unlocks it in place', async () => {
  laneWidth(1200)
  renderPrototype(<ThreeCards />)
  pointerDrag(card('커피'), 10, 210)
  expect(card('커피')).toHaveAccessibleName(/2026-11–2026-11 · 고정/)
  await userEvent.click(card('커피'))
  expect(card('커피')).toHaveAccessibleName(/2026-11–2026-11$/)
})
it('treats a press under 4px as a click that toggles the lock, not the effect editor, and ignores the click after a drag', () => {
  laneWidth(1200)
  const edit = vi.fn()
  renderPrototype(<ThreeCards edit={edit} />)
  pointerDrag(card('커피'), 10, 13)
  fireEvent.click(card('커피'))
  expect(card('커피')).toHaveAccessibleName(/2026-09–2026-09 · 고정/)
  pointerDrag(card('커피'), 10, 13)
  fireEvent.click(card('커피'))
  expect(card('커피')).toHaveAccessibleName(/2026-09–2026-09$/)
  // 끈 뒤 따라오는 click 은 무시한다 — 끌어서 잠긴 채로 남는다
  pointerDrag(card('커피'), 10, 210)
  fireEvent.click(card('커피'))
  expect(card('커피')).toHaveAccessibleName(/2026-11–2026-11 · 고정/)
  expect(edit).not.toHaveBeenCalled()
})
it('moves a locked live card and keeps it locked, but not non-editable, cancelled, or unmeasurable drags', () => {
  laneWidth(1200)
  // live 의 잠금은 "다시 찾기 때 이 자리에 고정" 이다 — 사장님은 잠긴 카드도 옮긴다 (Spec 2026-09-25 F-6)
  const { unmount } = renderPrototype(<ThreeCards live={{ locks: { a: true } }} />)
  pointerDrag(card('커피'), 10, 210)
  expect(card('커피')).toHaveAccessibleName(/2026-11–2026-11 · 고정/)
  unmount()
  const busy = renderPrototype(<ThreeCards live={{ busy: true }} />)
  pointerDrag(card('커피'), 10, 210)
  expect(card('커피')).toHaveAccessibleName(/2026-09–2026-09/)
  busy.unmount()
  const cancelled = renderPrototype(<ThreeCards />)
  fireEvent.pointerDown(card('커피'), { button: 0, pointerId: 1, clientX: 10 })
  fireEvent.pointerMove(card('커피'), { pointerId: 1, clientX: 210 })
  fireEvent.pointerCancel(card('커피'), { pointerId: 1 })
  expect(card('커피')).toHaveAccessibleName(/2026-09–2026-09$/)
  cancelled.unmount()
  laneWidth(0)
  renderPrototype(<ThreeCards />)
  pointerDrag(card('커피'), 10, 210)
  expect(card('커피')).toHaveAccessibleName(/2026-09–2026-09/)
})
it('clamps a drag to the last start month that keeps the run inside the year', () => {
  laneWidth(1200)
  renderPrototype(<ThreeCards />)
  pointerDrag(card('직원'), 10, 910)
  expect(card('직원')).toHaveAccessibleName(/2027-05–2027-08/)
  expect(card('직원')).not.toHaveAttribute('draggable')
})
it('gives each live card its own row with its effect band and connector, while the demo keeps packed rows', () => {
  const { unmount } = renderPrototype(<ThreeCards live={{ effectBands: { a: [{ id: 'x', startOffset: 3, endOffset: 5, label: '매출 13% 증가' }] } }} />)
  const buttons = ['커피', '인테리어', '직원'].map(card)
  expect(new Set(buttons.map((b) => b.parentElement)).size).toBe(3)
  const band = screen.getByRole('button', { name: /커피 나비효과, 매출 13% 증가, 2026-12부터 2027-02까지/ })
  expect(band).toHaveTextContent('매출 13% 증가')
  expect(band.parentElement).toBe(buttons[0]!.parentElement)
  const connectors = Array.from(band.parentElement!.querySelectorAll<HTMLElement>('[aria-hidden="true"]'))
  expect(connectors.some((el) => /^calc\(4\.16/.test(el.style.left))).toBe(true)
  unmount()
  renderPrototype(<prototypeWindow.SimPlace picked={['a', 'b', 'c']} spans={{ a: [0, 0], b: [4, 4], c: [5, 8] }}
    plans={{ a: { starts: [0], len: 1 }, b: { starts: [4], len: 1 }, c: { starts: [5], len: 4 } }} />)
  const demo = ['a', 'b', 'c'].map(card)
  expect(new Set(demo.map((b) => b.parentElement)).size).toBe(1)
})
it('rounds graph labels to whole 만원 and shows month labels instead of YYYY-MM', () => {
  const rows = monthly.map((row, i) => (i === 0 ? { ...row, endingBalance: 9652860 } : row))
  renderPrototype(<prototypeWindow.SimPlace picked={['c', 'd']} spans={{ c: [5, 8], d: [3, 4] }}
    plans={{ c: { starts: [5], len: 4 }, d: { starts: [3], len: 2 } }}
    live={{ monthly: rows, labels: { c: '직원', d: '광고' }, locks: {}, onSave: vi.fn() }} />)
  const graph = within(screen.getByRole('region', { name: '월별 예상 잔액 그래프 스크롤' }))
  expect(graph.getByText('965')).toBeVisible()
  expect(graph.queryByText('965.286')).not.toBeInTheDocument()
  expect(graph.getByText('2026년 9월')).toBeVisible()
  expect(graph.getByText('10월')).toBeVisible()
  expect(graph.getByText('2027년 1월')).toBeVisible()
  const timeline = within(screen.getByRole('region', { name: '1년 배치 스크롤' }))
  expect(timeline.getByText('2026년 9월')).toBeVisible()
  expect(timeline.getByText('2027년 1월')).toBeVisible()
  expect(screen.getByText('2027년 2월–5월 · 4개월')).toBeVisible()
  expect(screen.getByText('2026년 12월–2027년 1월 · 2개월')).toBeVisible()
})

/* Spec 2026-09-25-live-ripple-relative-period-and-fixed-lanes §C · §D */
const bandOf = (offsets: [number, number]) => ({ id: 'x', startOffset: offsets[0], endOffset: offsets[1], label: '매출 13% 증가' })
it('moves the effect band with its card, also while the card is being dragged', () => {
  laneWidth(1200)
  renderPrototype(<ThreeCards live={{ effectBands: { a: [bandOf([2, 3])] } }} />)
  expect(screen.getByRole('button', { name: /커피 나비효과, 매출 13% 증가, 2026-11부터 2026-12까지$/ })).toBeInTheDocument()
  fireEvent.pointerDown(card('커피'), { button: 0, pointerId: 1, clientX: 10 })
  fireEvent.pointerMove(card('커피'), { pointerId: 1, clientX: 210 })
  expect(screen.getByRole('button', { name: /커피 나비효과, 매출 13% 증가, 2027-01부터 2027-02까지$/ })).toBeInTheDocument()
  fireEvent.pointerUp(card('커피'), { pointerId: 1, clientX: 210 })
  expect(screen.getByRole('button', { name: /커피 나비효과, 매출 13% 증가, 2027-01부터 2027-02까지$/ })).toBeInTheDocument()
})
it('keeps live rows in the picked order when a card moves past the others', () => {
  laneWidth(1200)
  renderPrototype(<ThreeCards />)
  const order = () => screen.getAllByRole('button', { name: /배치 1회차/ }).map((b) => b.getAttribute('aria-label')!.split(' ')[0])
  expect(order()).toEqual(['커피', '인테리어', '직원'])
  pointerDrag(card('커피'), 10, 710)
  expect(card('커피')).toHaveAccessibleName(/2027-04–2027-04/)
  expect(order()).toEqual(['커피', '인테리어', '직원'])
})
it('cuts a band at the last month and says the rest is not calculated', () => {
  renderPrototype(<ThreeCards live={{ effectBands: { c: [bandOf([4, 9])] } }} />)
  expect(screen.getByRole('button', {
    name: '직원 나비효과, 매출 13% 증가, 2027-06부터 2027-08까지, 2027-08 이후는 계산에서 빠져요',
  })).toBeInTheDocument()
})
it('shows a note instead of a band when the effect starts outside the year, and opens the editor from it', () => {
  const edit = vi.fn()
  renderPrototype(<ThreeCards edit={edit} live={{ effectBands: { c: [bandOf([7, 8]), { ...bandOf([0, 1]), id: 'y' }] } }} />)
  expect(screen.queryByRole('button', { name: /직원 나비효과, 매출 13% 증가, 2027-05부터/ })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: /직원 나비효과, 매출 13% 증가, 2027-02부터 2027-03까지$/ })).toBeInTheDocument()
  const note = screen.getByRole('button', { name: '직원 나비효과가 1년 밖에서 시작돼 이번 계산에서 빠져요' })
  expect(note).toHaveTextContent('나비효과가 1년 밖에서 시작돼 이번 계산에서 빠져요')
  fireEvent.click(note)
  expect(edit).toHaveBeenCalledWith('c', expect.anything())
})
