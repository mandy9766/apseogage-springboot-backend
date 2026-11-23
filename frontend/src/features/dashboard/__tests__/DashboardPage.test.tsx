import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { DashboardPage } from '../DashboardPage'
import type { DashboardLoader, DashboardSnapshot } from '../model'
import { demoDashboard } from '../sample'

afterEach(cleanup)
const ready: DashboardLoader = async () => demoDashboard
const renderPage = (load: DashboardLoader = ready) =>
  render(
    <MemoryRouter>
      <DashboardPage businessId="demo-business" storeId="demo-store" load={load} />
    </MemoryRouter>,
  )

describe('FE-008 대시보드', () => {
  it('프로토타입 메뉴와 계획 일정을 제공하고 일정을 누르면 해당 월 수치를 연다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('가을, 한 걸음 더')
    expect(screen.getByRole('link', { name: '내 가게 진단' })).toHaveAttribute('href', '/diagnosis')
    expect(screen.getByRole('link', { name: 'AI에게 물어보기' })).toHaveAttribute(
      'href',
      '/ai/chat',
    )
    expect(screen.getByRole('link', { name: '시뮬레이션 히스토리' })).toHaveAttribute(
      'href',
      '/scenarios/saved',
    )
    const schedule = screen.getByRole('region', { name: '맞춤 계획 일정' })
    await user.click(within(schedule).getByRole('button', { name: /직원 1명 채용/ }))
    const detail = screen.getByRole('region', { name: '선택 월 상세' })
    expect(within(detail).getByRole('heading', { name: '2026년 11월' })).toBeInTheDocument()
    expect(within(detail).getByText('-3,200,000원')).toBeInTheDocument()
  })

  it('일정이 비어 있으면 샘플 일정을 대신 채우지 않는다', async () => {
    renderPage(async () => ({ ...demoDashboard, planSchedule: [] }))
    expect(await screen.findByText('예정된 계획 일정이 없어요.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /직원 1명 채용/ })).not.toBeInTheDocument()
  })

  it('추가 수치는 처음에는 접어두고 요청했을 때 같은 결과의 KPI를 표시한다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('가을, 한 걸음 더')
    expect(screen.getByRole('region', { name: '핵심 지표' })).not.toBeVisible()
    await user.click(screen.getByText('상세 수치와 데이터 기준'))
    expect(
      within(screen.getByRole('region', { name: '핵심 지표' })).getByText('+3,800,000원'),
    ).toBeInTheDocument()
  })

  it('같은 결과로 선/막대를 전환하고 선택 월의 정확한 유입·유출을 보여준다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('가을, 한 걸음 더')
    await user.click(screen.getByText('상세 수치와 데이터 기준'))
    const kpis = screen.getByRole('region', { name: '핵심 지표' })
    expect(within(kpis).getByText('+3,800,000원')).toBeInTheDocument()
    expect(screen.getByRole('img', { name: /비교 보기/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '전망 보기' }))
    expect(screen.getByRole('img', { name: /전망 보기/ })).toBeInTheDocument()
    expect(within(kpis).getByText('+3,800,000원')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /^2026년 11월 상세 보기/ }))
    const detail = screen.getByRole('region', { name: '선택 월 상세' })
    expect(within(detail).getByText('-3,200,000원')).toBeInTheDocument()
    expect(within(detail).getByText('19,800,000원')).toBeInTheDocument()
    expect(within(detail).getByText('23,000,000원')).toBeInTheDocument()
    expect(screen.getByText('샘플 데이터')).toBeInTheDocument()
  })

  it('로딩 중에는 이전/임의 KPI를 표시하지 않는다', () => {
    renderPage(() => new Promise(() => {}))
    expect(screen.getByRole('status')).toHaveTextContent('불러오고 있어요')
    expect(screen.queryByRole('region', { name: '핵심 지표' })).not.toBeInTheDocument()
  })

  it('빈 결과는 0원 그래프 대신 데이터 연결 진입을 제공한다', async () => {
    renderPage(async () => null)
    expect(
      await screen.findByRole('heading', { name: '아직 표시할 결과가 없어요' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '데이터 연결하기' })).toHaveAttribute(
      'href',
      '/connections',
    )
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })

  it('실패를 정상 샘플로 대체하지 않고 재시도 성공 후 결과를 표시한다', async () => {
    const user = userEvent.setup()
    const load = vi
      .fn<DashboardLoader>()
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(demoDashboard)
    renderPage(load)
    expect(await screen.findByRole('alert')).toHaveTextContent('불러오지 못했어요')
    expect(screen.queryByText('가을, 한 걸음 더')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '다시 불러오기' }))
    expect(await screen.findByText('가을, 한 걸음 더')).toBeInTheDocument()
  })

  it('다른 사업장으로 바꾸면 기존 결과를 숨기고 늦은 응답을 무시한다', async () => {
    let resolveOld: (data: DashboardSnapshot) => void = () => {}
    const load: DashboardLoader = ({ businessId }) =>
      businessId === 'demo-business'
        ? new Promise((resolve) => {
            resolveOld = resolve
          })
        : Promise.resolve({
            ...demoDashboard,
            businessId,
            storeName: '새 매장',
            result: { ...demoDashboard.result, label: '새 계획' },
          })
    const view = renderPage(load)
    view.rerender(
      <MemoryRouter>
        <DashboardPage businessId="new-business" storeId="demo-store" load={load} />
      </MemoryRouter>,
    )
    await screen.findByText('새 계획')
    await act(async () => resolveOld(demoDashboard))
    expect(screen.getByText('새 계획')).toBeInTheDocument()
    expect(screen.queryByText('가을, 한 걸음 더')).not.toBeInTheDocument()
  })

  it('다른 사업장의 응답을 받으면 정보 노출 없이 오류를 표시한다', async () => {
    renderPage(async () => ({ ...demoDashboard, businessId: 'wrong' }))
    await screen.findByRole('alert')
    expect(screen.queryByText('망원동 커피클럽')).not.toBeInTheDocument()
  })

  it('BASELINE은 기본 예상으로 표시하고 월말 해상도로 월중 안전을 단정하지 않는다', async () => {
    renderPage(async () => ({
      ...demoDashboard,
      result: { ...demoDashboard.result, type: 'BASELINE', label: 'internal baseline' },
      summary: { ...demoDashboard.summary, riskResolution: 'MONTHLY', minimumBalanceAt: '2026-11' },
    }))
    await waitFor(() =>
      expect(screen.getByRole('region', { name: '적용 결과 요약' })).toHaveTextContent('기본 예상'),
    )
    expect(screen.getByText(/월중 자금 부족 여부는 별도 확인/)).toBeInTheDocument()
    expect(screen.queryByText('internal baseline')).not.toBeInTheDocument()
  })
})
