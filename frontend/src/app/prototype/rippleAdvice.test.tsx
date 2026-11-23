import { cleanup, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { confirmMergedRipples, renderPrototype } from './renderPrototype'

/**
 * 나비효과 모달의 CARD-10 추천 (FE-011 MR 4).
 *
 * 프로토타입 테스트에는 인증·사업장 맥락이 없다. 그래서 여기서 검증하는 것은
 * **문맥이 없을 때의 경로**다 — 빈 ID 로 서버를 부르지 않고, 안내는 "매장 연결"을 가리키며,
 * 그래도 직접 입력과 실행이 살아 있어야 한다 (FR-AI-013).
 */
beforeEach(() => {
  window.scrollTo = vi.fn()
  window.location.hash = 'sim-place'
})
afterEach(() => {
  cleanup()
  window.location.hash = ''
})

const openRipple = async (user: ReturnType<typeof userEvent.setup>) => {
  await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
  return screen.getByRole('dialog')
}

it('매장 기준을 확인하지 못하면 매장 연결을 가리킨다 — AI 실패와 다른 안내다', async () => {
  const user = userEvent.setup()
  renderPrototype()
  const dialog = await openRipple(user)

  expect(dialog).toHaveTextContent('매장 기준 정보를 확인할 수 없어요')
  // AI 만 실패한 경우의 문구가 같이 나오면 사장님이 무엇을 해야 할지 알 수 없다.
  expect(dialog).not.toHaveTextContent('지금은 추천을 만들지 못했어요')
})

it('추천이 없어도 비율 직접 입력과 실행 경로가 남는다 (FR-AI-013)', async () => {
  const user = userEvent.setup()
  renderPrototype()
  await confirmMergedRipples(user)
  const dialog = within(await openRipple(user))

  const pct = dialog.getByLabelText('매출 효과 비율 (%)')
  await user.clear(pct)
  await user.type(pct, '9')
  expect(pct).toHaveDisplayValue('9')

  await user.click(dialog.getByRole('button', { name: /시뮬레이션에 적용하기/ }))
  expect(screen.getByRole('button', { name: /결과 보기/ })).toBeEnabled()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
// CI Job 585249: 여러 카드 확정 → 직접 입력 → 적용까지 15,391ms에 중단됐다.
// 이 다단계 사용자 흐름만 여유를 둔다. 전역 test/waitFor 제한과 모든 assertion은 유지한다.
}, 30_000)

it('근거를 확인하지 못했으면 근거 버전을 지어내지 않는다', async () => {
  const user = userEvent.setup()
  renderPrototype()
  const dialog = await openRipple(user)

  expect(dialog).not.toHaveTextContent('근거 버전')
})

it('저장 전 종합 영향 자리를 모달에 둔다 (FR-SCN-022)', async () => {
  const user = userEvent.setup()
  renderPrototype()
  const dialog = await openRipple(user)

  expect(dialog).toHaveTextContent('저장 전 종합 영향')
})

it('문맥이 없으면 요약을 부르지 않는다 — 버튼을 내지 않는다', async () => {
  const user = userEvent.setup()
  renderPrototype()
  await openRipple(user)

  expect(screen.queryByRole('button', { name: '요약 보기' })).not.toBeInTheDocument()
  // 요약이 없어도 적용은 그대로 된다 (FR-AI-013).
  expect(screen.getByRole('button', { name: /시뮬레이션에 적용하기/ })).toBeEnabled()
})
