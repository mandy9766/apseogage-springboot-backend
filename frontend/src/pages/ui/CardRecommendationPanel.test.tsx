import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { CardRecommendationPanel } from './CardRecommendationPanel'
import type { RecommendationResult } from '@/features/card-library'
import { confirmRecommendationDraft } from '@/features/card-library'

afterEach(cleanup)
const result: RecommendationResult = {
  available: true, basis: { twinVersion: 14, dataAsOf: '2026-09-08T01:00:00Z' }, limitations: ['성과를 보장하지 않아요'],
  suggestions: [{ suggestionId: 'suggestion_01', title: '주문이 늘 수 있어요', reason: '광고로 가게를 알릴 수 있어요',
    effectType: 'REVENUE_RATE_CHANGE', direction: 'INCREASE', rateBasis: 'BASELINE_REVENUE',
    sourceRefs: [{ type: 'GENERAL', referenceId: null, label: '일반적인 가설', asOf: null }], limitations: [] }],
}
const context = { businessId: 'b', storeId: 's', twinVersion: 14 }

it('문맥이 없으면 요청하지 않고 직접 입력 안내를 유지한다', () => {
  render(<CardRecommendationPanel title="광고" directEffects={[]} onConfirm={vi.fn()} />)
  expect(screen.getByRole('button', { name: '추천 받기' })).toBeDisabled()
  expect(screen.getByRole('status')).toHaveTextContent('카드 금액은 계속 직접 입력')
})

it('출처를 표시하고 클릭만으로 값을 만들거나 확정하지 않는다', async () => {
  const user = userEvent.setup()
  const onConfirm = vi.fn()
  render(<CardRecommendationPanel context={context} title="광고" directEffects={[]} recommender={async () => result} onConfirm={onConfirm} />)
  await user.click(screen.getByRole('button', { name: '추천 받기' }))
  expect(await screen.findByText('일반 가설 · 일반적인 가설')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: '주문이 늘 수 있어요 효과 입력' }))
  expect(screen.getByLabelText('변화율 (%)')).toHaveValue('')
  expect(screen.getByLabelText('적용 기간 (개월)')).toHaveValue('')
  expect(screen.getByRole('checkbox')).not.toBeChecked()
  expect(onConfirm).not.toHaveBeenCalled()
  await user.click(screen.getByRole('button', { name: '초안에 반영' }))
  expect(screen.getByRole('alert')).toBeInTheDocument()
  await user.type(screen.getByLabelText('변화율 (%)'), '2.5')
  await user.type(screen.getByLabelText('실행 후 시작 (개월)'), '0')
  await user.type(screen.getByLabelText('적용 기간 (개월)'), '3')
  await user.click(screen.getByRole('checkbox'))
  await user.click(screen.getByRole('button', { name: '초안에 반영' }))
  expect(onConfirm).toHaveBeenCalledWith(expect.objectContaining({ value: 0.025, valueUnit: 'RATE', durationMonths: 3, confirmedByUser: true }))
})

it('매장이 바뀌면 취소를 무시한 이전 응답도 표시하지 않는다', async () => {
  const user = userEvent.setup()
  let finish!: (value: RecommendationResult) => void
  const call = vi.fn(() => new Promise<RecommendationResult>(resolve => { finish = resolve }))
  const props = { title: '광고', directEffects: [], recommender: call, onConfirm: vi.fn() }
  const view = render(<CardRecommendationPanel {...props} context={context} />)
  await user.click(screen.getByRole('button', { name: '추천 받기' }))
  view.rerender(<CardRecommendationPanel {...props} context={{ ...context, storeId: 'other' }} />)
  await act(async () => { finish(result) })
  expect(screen.queryByText('주문이 늘 수 있어요')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '추천 받기' })).toBeEnabled()
})

it.each([null, { ...result, available: false, suggestions: [] }])('실패 시 기준 유무에 맞게 안내한다', async response => {
  const user = userEvent.setup()
  render(<CardRecommendationPanel context={context} title="광고" directEffects={[]} recommender={async () => response} onConfirm={vi.fn()} />)
  await user.click(screen.getByRole('button', { name: '추천 받기' }))
  expect(await screen.findByRole('status')).toHaveTextContent(response ? '잠시 후 다시' : '매장 연결')
})

it('비용 비율에 매출 분모를 허용하지 않고 빈 값과 0을 구분한다', () => {
  const suggestion = { ...result.suggestions[0]!, effectType: 'EXPENSE_RATE_CHANGE' as const }
  const input = { value: '0', direction: 'INCREASE' as const, rateBasis: 'BASELINE_REVENUE', startOffsetMonths: '0', durationMonths: '1', confirmed: true }
  expect(confirmRecommendationDraft(suggestion, input).error).toContain('운영비')
  expect(confirmRecommendationDraft(suggestion, { ...input, rateBasis: 'BASELINE_OPERATING_EXPENSE' }).draft?.value).toBe(0)
  expect(confirmRecommendationDraft(suggestion, { ...input, value: '' }).draft).toBeUndefined()
})
