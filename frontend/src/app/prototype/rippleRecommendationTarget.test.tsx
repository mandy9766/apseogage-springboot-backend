import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

/**
 * 미리보기 나비효과 모달의 CARD-10 요청 (Spec 2026-09-27 butterfly-recommendation-stability).
 *
 * 카드 키는 한글 제목·프리셋 ID·`custom:이름`·저장 카드 ID 중 하나다. 예전에는 한글 제목만
 * 프리셋으로 풀려서, 프리셋 ID·카드 ID 가 그대로 카드 이름(`customTitle`)으로 LLM 에 갔다 (NFR-034).
 */
await import('./PrototypeV7App')

let card10Bodies: Record<string, unknown>[] = []
let card10Answer: () => Promise<Response>

const jsonResponse = (body: unknown) =>
  new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'content-type': 'application/json' },
  })

const suggestion = (id: string, title: string, effectType: string, direction: string) => ({
  suggestionId: id,
  title,
  reason: title + ' 이유',
  effectType,
  direction,
  rateBasis: null,
  sourceRefs: [],
  limitations: [],
})

beforeEach(() => {
  window.scrollTo = vi.fn()
  card10Bodies = []
  card10Answer = async () =>
    jsonResponse({ status: 'UNAVAILABLE', context: null, suggestions: [], limitations: [] })
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input).includes('card-effect-recommendations')) {
        card10Bodies.push(JSON.parse(String(init?.body ?? '{}')))
        return card10Answer()
      }
      return jsonResponse({})
    }),
  )
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const openRipple = async (key: string) => {
  const user = userEvent.setup()
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <prototypeWindow.SimPlace
        picked={[key]}
        spans={{ [key]: [0, 2] }}
        plans={{ [key]: { starts: [0], len: 3 } }}
        autos={{}}
        amounts={{ [key]: -100 }}
        recommendationContext={{ businessId: 'b1', storeId: 's1', twinVersion: 7 }}
      />
    </QueryClientProvider>,
  )
  await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
  return { user, dialog: screen.getByRole('dialog') }
}

it('한글 제목 키는 지금처럼 프리셋으로 묻는다', async () => {
  await openRipple('광고비 집행')
  await waitFor(() => expect(card10Bodies).toHaveLength(1))
  expect(card10Bodies[0]).toMatchObject({ presetId: 'run-ads', customTitle: null })
})

it('프리셋 ID 키는 ID 를 카드 이름으로 보내지 않고 프리셋으로 묻는다', async () => {
  await openRipple('run-ads')
  await waitFor(() => expect(card10Bodies).toHaveLength(1))
  expect(card10Bodies[0]).toMatchObject({ presetId: 'run-ads', customTitle: null })
})

it('사용자 정의 카드는 접두어를 뗀 이름으로 묻는다', async () => {
  await openRipple('custom:동네 전단지')
  await waitFor(() => expect(card10Bodies).toHaveLength(1))
  expect(card10Bodies[0]).toMatchObject({ presetId: null, customTitle: '동네 전단지' })
})

it('풀 수 없는 키(저장 카드 ID)는 묻지 않고, 직접 입력은 그대로 된다 (FR-AI-013)', async () => {
  const { user, dialog } = await openRipple('card_01ABCDEF')
  expect(dialog).toHaveTextContent('이 카드는 추천을 준비하지 못했어요')
  // 매장 연결 문제가 아니다 — 그 안내를 내지 않는다.
  expect(dialog).not.toHaveTextContent('매장 기준 정보를 확인할 수 없어요')
  expect(card10Bodies).toHaveLength(0)

  const pct = within(dialog).getByLabelText('매출 효과 비율 (%)')
  await user.clear(pct)
  await user.type(pct, '7')
  expect(pct).toHaveDisplayValue('7')
  expect(card10Bodies).toHaveLength(0)
})

it('지출이 줄어드는 추천은 좋은 쪽(+)이다 — 저장 초안 모달과 같은 부호식', async () => {
  card10Answer = async () =>
    jsonResponse({
      status: 'AVAILABLE',
      context: { twinVersion: 7, dataAsOf: '2026-09-27' },
      suggestions: [
        suggestion('s1', '운영비 비율이 줄 수 있어요', 'EXPENSE_RATE_CHANGE', 'DECREASE'),
        suggestion('s2', '광고비가 늘 수 있어요', 'RECURRING_EXPENSE', 'INCREASE'),
      ],
      limitations: [],
    })
  await openRipple('광고비 집행')
  const chip = async (title: string) => (await screen.findByText(title)).closest('[title]')!
  expect(await chip('운영비 비율이 줄 수 있어요')).toHaveTextContent('+')
  expect(await chip('광고비가 늘 수 있어요')).toHaveTextContent('−')
})

it('응답을 기다리는 동안 자리표시 칩을 보이고 응답 뒤 없앤다', async () => {
  let release: () => void = () => {}
  const gate = new Promise<void>((resolve) => (release = resolve))
  card10Answer = async () => {
    await gate
    return jsonResponse({
      status: 'AVAILABLE',
      context: { twinVersion: 7, dataAsOf: '2026-09-27' },
      suggestions: [suggestion('s1', '매출이 늘 수 있어요', 'REVENUE_RATE_CHANGE', 'INCREASE')],
      limitations: [],
    })
  }
  const { dialog } = await openRipple('광고비 집행')
  expect(await within(dialog).findByText('추천을 확인하고 있어요.')).toBeInTheDocument()
  expect(dialog.querySelectorAll('.recommendation-placeholder')).toHaveLength(2)

  release()
  expect(await within(dialog).findByText('매출이 늘 수 있어요')).toBeInTheDocument()
  expect(dialog.querySelectorAll('.recommendation-placeholder')).toHaveLength(0)
})
