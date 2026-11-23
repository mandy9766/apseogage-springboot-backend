import { cleanup, fireEvent, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { renderPrototype } from './renderPrototype'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

beforeAll(() => {
  window.scrollTo = vi.fn()
})
afterEach(() => {
  cleanup()
  window.location.hash = ''
})
describe('S15P21A308-305 / FE-021 편집 세션', () => {
  it('히스토리를 보고 시뮬레이션 메뉴로 돌아오면 보관한 초안을 계속 편집한다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    await user.click(screen.getByRole('button', { name: '시뮬레이션 히스토리' }))
    await screen.findByRole('heading', { name: '시뮬레이션 히스토리', level: 1 })
    await user.click(screen.getByRole('button', { name: '시뮬레이션 돌려보기' }))
    expect(screen.getByTitle('고정 해제')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '초안 관리' })).toBeInTheDocument()
  })

  it('자동 배치를 켰다 끈 초안도 기간 단계 왕복 후 잠금을 잃지 않는다', async () => {
    window.location.hash = 'sim-pick'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getByRole('button', { name: /2장으로 시작/ }))
    await user.click(screen.getAllByRole('button', { name: /알아서 정해주세요/ })[0]!)
    await user.click(screen.getAllByRole('button', { name: /알아서 정해주세요/ })[0]!)
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    await user.click(screen.getByRole('button', { name: /이전/ }))
    await user.click(screen.getByRole('button', { name: /이전/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(screen.getByTitle('고정 해제')).toBeInTheDocument()
  })

  it('현재 적용 결과를 확인하지 못하면 계획 수정으로 새 초안을 만들지 않는다', () => {
    window.location.hash = 'dash-plan'
    renderPrototype()
    expect(screen.queryByRole('button', { name: '계획 수정하기' })).not.toBeInTheDocument()
    expect(screen.getByText('로그인한 뒤 확인해 주세요.')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(window.location.hash).toBe('#dash-plan')
  })

  it('잠금은 이전 단계 왕복 후에도 유지된다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    // 되돌리기·다시 실행은 배치 화면에서 뺐다
    expect(screen.queryByRole('button', { name: '되돌리기' })).not.toBeInTheDocument()
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    expect(screen.getByTitle('고정 해제')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /이전/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(screen.getByTitle('고정 해제')).toBeInTheDocument()
  })

  it('배치 메모는 번호가 겹치지 않고 화면을 벗어나면 사라진다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    expect(screen.getByText(/배치 메모는.*화면/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '지금 배치 저장' }))
    await user.click(screen.getByRole('button', { name: '지금 배치 저장' }))
    await user.click(screen.getByRole('button', { name: '배치 메모 1 삭제' }))
    await user.click(screen.getByRole('button', { name: '지금 배치 저장' }))
    expect(screen.getByRole('button', { name: '메모 3' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '메모 2' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /이전/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(screen.queryByRole('button', { name: '메모 2' })).not.toBeInTheDocument()
  })

  it('카드 금액은 현재 초안에만 보관하고 단계 왕복 후 소수 금액과 취소를 유지한다', async () => {
    window.location.hash = 'sim-pick'
    const user = userEvent.setup()
    const original = prototypeWindow.SIM_MONEY['직원 채용']
    renderPrototype()
    await user.click(screen.getAllByTitle('금액 고치기')[0]!)
    const input = screen.getByRole('textbox', { name: '직원 채용 금액 (만원)' })
    await user.clear(input)
    await user.type(input, '1.5{Enter}') // 부호는 받지 않는다 — 방향은 카드가 정한다 (FE-012)
    expect(screen.getByRole('button', { name: /-1.5만원/ })).toBeInTheDocument()
    expect(prototypeWindow.SIM_MONEY['직원 채용']).toBe(original)
    await user.click(screen.getByRole('button', { name: /2장으로 시작/ }))
    await user.click(screen.getByRole('button', { name: /이전/ }))
    expect(screen.getByRole('button', { name: /-1.5만원/ })).toBeInTheDocument()
    await user.click(screen.getAllByTitle('금액 고치기')[0]!)
    await user.clear(screen.getByRole('textbox', { name: '직원 채용 금액 (만원)' }))
    await user.type(screen.getByRole('textbox', { name: '직원 채용 금액 (만원)' }), '9{Escape}')
    expect(screen.getByRole('button', { name: /-1.5만원/ })).toBeInTheDocument()
  })

  // CI #635696: one long scenario repeated every modal and the full editor round-trip,
  // exceeding 15s on the shared runner. Keep each outcome independent and scope modal
  // queries to the dialog so they do not scan the underlying placement timeline.
  it('초안 이름을 변경하고 서버 임시 저장을 성공 처리하지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getByRole('button', { name: '초안 관리' }))
    const dialog = within(screen.getByRole('dialog', { name: '현재 초안' }))
    const name = dialog.getByRole('textbox', { name: '초안 이름' })
    expect(name).toHaveFocus()
    expect(dialog.getByRole('button', { name: '서버에 임시 저장' })).toBeDisabled()
    expect(dialog.getByText(/아직 서버 초안 저장에 연결되지/)).toBeInTheDocument()
    await user.clear(name)
    await user.paste('겨울 계획')
    await user.click(dialog.getByRole('button', { name: '이름 변경' }))
    expect(screen.getByText('겨울 계획')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('새 초안 생성을 취소하면 기존 카드 잠금을 유지한다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    await user.click(screen.getByRole('button', { name: '초안 관리' }))
    await user.click(within(screen.getByRole('dialog', { name: '현재 초안' }))
      .getByRole('button', { name: '새 초안 만들기' }))
    await user.click(within(screen.getByRole('dialog', { name: '아직 저장하지 않았어요' }))
      .getByRole('button', { name: '계속 편집하기' }))
    expect(screen.getByTitle('고정 해제')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('새 초안 생성을 확정하면 기존 이름과 잠금을 초기화한다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    await user.click(screen.getByRole('button', { name: '초안 관리' }))
    const dialog = within(screen.getByRole('dialog', { name: '현재 초안' }))
    await user.clear(dialog.getByRole('textbox', { name: '초안 이름' }))
    await user.paste('겨울 계획')
    await user.click(dialog.getByRole('button', { name: '이름 변경' }))
    expect(screen.getByText('겨울 계획')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '초안 관리' }))
    await user.click(within(screen.getByRole('dialog', { name: '현재 초안' }))
      .getByRole('button', { name: '새 초안 만들기' }))
    await user.click(within(screen.getByRole('dialog', { name: '아직 저장하지 않았어요' }))
      .getByRole('button', { name: '편집 내용 버리고 새로 만들기' }))
    expect(screen.getByRole('button', { name: /2장으로 시작/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /2장으로 시작/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(screen.queryByTitle('고정 해제')).not.toBeInTheDocument()
    expect(screen.queryByText('겨울 계획')).not.toBeInTheDocument()
  })

  it('수정한 초안이 있으면 새로고침/닫기에 유실 경고를 등록한다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    const event = new Event('beforeunload', { cancelable: true })
    fireEvent(window, event)
    expect(event.defaultPrevented).toBe(true)
  })
})
