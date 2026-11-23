import { act, cleanup, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { useSession } from '@/features/auth'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

const preset = (presetId = 'server-hire', title = '서버 직원 채용', patch = {}) => ({
  presetId, title, icon: 'users', category: 'STAFF', kind: 'DECISION',
  directInputSchema: {
    effectType: 'RECURRING_EXPENSE', valueUnit: 'KRW', amountBasis: 'MONTHLY',
    direction: 'INCREASE', rateBasis: null, required: true, min: 0, max: 1000000000000,
    defaultValue: null,
  },
  effectSchemas: [{ effectRole: 'DIRECT', effectType: 'RECURRING_EXPENSE', required: true,
    valueModes: ['DIRECT'], valueUnit: 'KRW', rateBasis: null }],
  scheduleSchema: { modes: ['USER_SELECTED', 'AUTO_PLACED'], monthFormat: 'YYYY-MM',
    nonContiguousAllowed: true, runDurationMonths: { min: 1, max: 12 } },
  relatedPresetIds: [], conflictPresetIds: [], ...patch,
})
const page = (content: unknown[], number = 0, totalPages = 1, totalElements = content.length) => ({
  content, page: { number, size: 100, totalElements, totalPages },
})
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json' },
})
const login = (id = 'usr_A') => useSession.getState().signIn({
  accessToken: `access-${id}`, refreshToken: `refresh-${id}`,
  user: { userId: id, email: null, nickname: '사용자' },
}, false)
const open = (props = {}) => {
  const SimPick = prototypeWindow.SimPick
  return renderPrototype(<SimPick {...props} />)
}

beforeEach(() => {
  window.scrollTo = vi.fn()
  login()
})
afterEach(() => {
  cleanup()
  useSession.getState().clear()
  vi.unstubAllGlobals()
})

it('인증된 CARD-01을 읽고 예시 금액·업종 카드 없이 서버 목록을 표시한다', async () => {
  const fetcher = vi.fn<typeof fetch>().mockResolvedValue(json(page([preset()])))
  vi.stubGlobal('fetch', fetcher)
  open({ picked: ['직원 채용'], amounts: { '서버 직원 채용': -280 } })
  expect(await screen.findByText('서버 직원 채용')).toBeInTheDocument()
  expect(fetcher).toHaveBeenCalledTimes(1)
  const [url, init] = fetcher.mock.calls[0]!
  expect(url).toBe('/api/v1/card-presets?category=ALL&page=0&size=100')
  expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer access-usr_A')
  expect(screen.getByTitle('금액 고치기')).toHaveTextContent('—')
  expect(screen.queryByText('직원 채용')).not.toBeInTheDocument()
  expect(screen.queryByText('원두 거래처 변경')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: /계획 저장 연결 준비 중/ })).toBeDisabled()
})

it('조회 실패를 예시로 바꾸지 않고 명시적인 재시도로 복구한다', async () => {
  const fetcher = vi.fn<typeof fetch>()
    .mockResolvedValueOnce(json({ code: 'SERVICE_UNAVAILABLE', message: 'down' }, 503))
    .mockResolvedValueOnce(json(page([preset()])))
  vi.stubGlobal('fetch', fetcher)
  open()
  expect(await screen.findByRole('alert')).toHaveTextContent('카드 목록')
  expect(screen.queryByText('직원 채용')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '카드 목록 다시 불러오기' }))
  expect(await screen.findByText('서버 직원 채용')).toBeInTheDocument()
})

it('빈 서버 목록을 빈 상태로 보여주고 카테고리·검색을 유지한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(page([], 0, 0))))
  open()
  expect(await screen.findByText('등록된 카드가 없어요.')).toBeInTheDocument()
  expect(screen.getByPlaceholderText('카드 검색')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: /^인력/ })).toBeInTheDocument()
  expect(screen.queryByText('직원 채용')).not.toBeInTheDocument()
})

it('총액·월별·회차 기준과 미확정 의미를 구분하고 숫자를 채우지 않는다', async () => {
  const base = preset()
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(page([
    preset('total', '설비 총액', { directInputSchema: { ...base.directInputSchema, effectType: 'ONE_TIME_EXPENSE', amountBasis: 'TOTAL' } }),
    preset('each', '회차 지출', { directInputSchema: { ...base.directInputSchema, effectType: 'ONE_TIME_EXPENSE', amountBasis: 'PER_EXECUTION' } }),
    preset('unknown', '의미 확인 카드', { directInputSchema: { ...base.directInputSchema, effectType: 'UNRESOLVED', amountBasis: 'UNRESOLVED', min: null, max: null } }),
    preset('rate', '비율 카드', { directInputSchema: { ...base.directInputSchema, effectType: 'REVENUE_RATE_CHANGE', valueUnit: 'RATE', amountBasis: 'UNRESOLVED', rateBasis: 'BASELINE_REVENUE', max: null } }),
  ]))))
  open()
  await screen.findByText('설비 총액')
  expect(screen.getByRole('button', { name: /총액.*—/ })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: /회차당.*—/ })).toBeInTheDocument()
  expect(screen.getByText('입력 기준 확인 필요')).toBeInTheDocument()
  expect(screen.getByText('% —')).toBeInTheDocument()
  expect(screen.getAllByTitle('금액 고치기')).toHaveLength(2)
})

it('서버 카드의 금액 편집과 담기는 별개이고 같은 이름도 presetId로 구분한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(page([
    preset('a', '같은 카드'), preset('b', '같은 카드'),
  ]))))
  const change = vi.fn()
  open({ onDraftChange: change })
  await screen.findAllByText('같은 카드')
  await userEvent.click(screen.getAllByTitle('금액 고치기')[0]!)
  await userEvent.type(screen.getByRole('textbox', { name: '같은 카드 금액 (만원)' }), '1.5{Enter}')
  expect(screen.getAllByTitle('금액 고치기')[0]).toHaveTextContent('-1.5만원')
  expect(screen.getAllByTitle('금액 고치기')[1]).toHaveTextContent('—')
  expect(screen.queryByRole('button', { name: '✓ 담음' })).not.toBeInTheDocument()
  await userEvent.click(screen.getAllByRole('button', { name: /^담기$/ })[0]!)
  expect(screen.getAllByRole('button', { name: '✓ 담음' })).toHaveLength(1)
  expect(change).not.toHaveBeenCalled()
})

it('카드 이름은 상세 화면을 열지 않고 금액 수정과 담기는 유지한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(page([preset('hire-staff', '직원 채용')]))))
  open()
  const title = await screen.findByText('직원 채용')
  expect(screen.queryByRole('button', { name: /^직원 채용$/ })).not.toBeInTheDocument()
  await userEvent.click(title)
  expect(screen.queryByRole('region', { name: '직원 채용 입력 안내' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '추천 받기' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: /^담기$/ }))
  expect(screen.getByRole('button', { name: '✓ 담음' })).toBeInTheDocument()
  await userEvent.click(screen.getByTitle('금액 고치기'))
  expect(screen.getByRole('textbox', { name: '직원 채용 금액 (만원)' })).toBeVisible()
})

it('페이지를 누락하지 않고 서버 카테고리와 제목으로 필터링한다', async () => {
  const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(json(page([preset()], 0, 2, 2)))
    .mockResolvedValueOnce(json(page([preset('machine', '서버 장비', { category: 'FACILITY' })], 1, 2, 2)))
  vi.stubGlobal('fetch', fetcher)
  open()
  await screen.findByText('서버 직원 채용')
  await userEvent.click(screen.getByRole('button', { name: /^매장 · 설비/ }))
  expect(screen.getByText('서버 장비')).toBeInTheDocument()
  expect(screen.queryByText('서버 직원 채용')).not.toBeInTheDocument()
  await userEvent.type(screen.getByPlaceholderText('카드 검색'), '서버 직원')
  expect(screen.getByText('서버 직원 채용')).toBeInTheDocument()
  expect(fetcher.mock.calls[1]![0]).toBe('/api/v1/card-presets?category=ALL&page=1&size=100')
})

it('사용자가 바뀌면 이전 응답과 선택을 새 계정에 적용하지 않는다', async () => {
  let finish!: (response: Response) => void
  const pending = new Promise<Response>((resolve) => { finish = resolve })
  const fetcher = vi.fn<typeof fetch>().mockReturnValueOnce(pending).mockResolvedValueOnce(json(page([preset('b', 'B의 목록')])))
  vi.stubGlobal('fetch', fetcher)
  open()
  await act(async () => { login('usr_B') })
  expect(await screen.findByText('B의 목록')).toBeInTheDocument()
  await act(async () => { finish(json(page([preset('a', 'A의 늦은 목록')]))) })
  expect(screen.queryByText('A의 늦은 목록')).not.toBeInTheDocument()
  expect(fetcher.mock.calls[0]![1]?.signal?.aborted).toBe(true)
})

it('로그인하지 않은 프로토타입은 예시라고 표시하고 CARD-01을 호출하지 않는다', async () => {
  useSession.getState().clear()
  const fetcher = vi.fn<typeof fetch>()
  vi.stubGlobal('fetch', fetcher)
  open()
  expect(screen.getByText(/화면 확인용 예시예요/)).toBeInTheDocument()
  expect(screen.getAllByText('직원 채용').length).toBeGreaterThan(0)
  expect(fetcher).not.toHaveBeenCalled()
})

it('실제 목록을 보던 세션이 끝나도 예시 목록으로 되돌아가지 않는다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(page([preset()]))))
  open()
  await screen.findByText('서버 직원 채용')
  await userEvent.click(screen.getByRole('button', { name: /^담기$/ }))
  await act(async () => { useSession.getState().clear() })
  expect(screen.queryByText('서버 직원 채용')).not.toBeInTheDocument()
  expect(screen.queryAllByText('직원 채용')).toHaveLength(0)
  expect(screen.getByRole('status')).toHaveTextContent('로그인')
})

it('allows a rate card to be picked and edited in percent while excluding settlement delay', async () => {
  const base = preset()
  const rate = preset('raise-price', '가격 인상', {actionType: 'PRICE_CHANGE', directInputSchema: {
    ...base.directInputSchema, effectType: 'REVENUE_RATE_CHANGE', valueUnit: 'RATE',
    rateBasis: 'BASELINE_REVENUE', max: null,
  }})
  const delay = preset('settlement-delay', '정산 지연', {actionType: 'SETTLEMENT_DELAY', directInputSchema: {
    ...base.directInputSchema, effectType: 'SETTLEMENT_DELAY', valueUnit: 'DAY', direction: 'NONE', max: null,
  }})
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(page([rate, delay]))))
  const next = vi.fn()
  open({persistenceEnabled: true, onNext: next})
  await screen.findByText('가격 인상')
  expect(screen.queryByText('정산 지연')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', {name: '담기'}))
  await userEvent.click(screen.getByTitle('비율 고치기'))
  await userEvent.type(screen.getByRole('textbox', {name: '가격 인상 비율 (%)'}), '12.5{Enter}')
  expect(screen.getByTitle('비율 고치기')).toHaveTextContent('12.5%')
  await userEvent.click(screen.getByRole('button', {name: /1장으로 시작/}))
  expect(next).toHaveBeenCalledWith(['raise-price'], expect.objectContaining({'raise-price': 12.5}), expect.any(Array))
})

it('does not present restored cards as invalid while the catalog is loading', () => {
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})))
  open({ persistenceEnabled: true, picked: ['saved-card'], amounts: { 'saved-card': -100 }, existingCards: [{cardId:'saved-card',presetId:'server-hire',title:'직원 채용',status:'COMPLETE',effects:[]}] })
  expect(screen.getByRole('button', { name: /카드 목록 불러오는 중/ })).toBeDisabled()
  expect(screen.queryByRole('button', { name: /입력 기준 확인이 필요한 카드/ })).not.toBeInTheDocument()
})
