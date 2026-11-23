import { act, cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import type { components } from '@/shared/api'
import { PrototypeResultReport } from '../index'

const resultId = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFG'
const otherId = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFH'
const reply: components['schemas']['AiResultExplanationResponse'] = {
  resultId,
  explanationStatus: 'VERIFIED',
  when: '서버가 확인한 위험 시점',
  howMuch: '서버가 확인한 금액 설명',
  whatIf: null,
  why: [{ cardId: null, label: '서버 원인', impactAmount: -123456, share: 1 }],
  basis: {
    twinVersion: 3,
    scenarioVersion: 2,
    engineVersion: 'test',
    dataSyncedAt: '2026-09-01T00:00:00+09:00',
    assumptions: ['서버 가정'],
  },
  verification: { checkedFigures: 1, mismatchCount: 0 },
  limitations: ['개선안은 아직 없어요.'],
  notice: null,
}
function stub(read = async () => Response.json(reply)) {
  const fetcher = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
    if (String(input).endsWith('/businesses'))
      return Promise.resolve(
        Response.json({
          content: [
            {
              businessId: 'biz_real',
              primaryStoreId: 'str_real',
              name: '실제 가게',
              role: 'OWNER',
            },
          ],
        }),
      )
    if (!String(input).endsWith('/explanation'))
      return Promise.resolve(Response.json({ code: 'RESULT_NOT_FOUND' }, { status: 404 }))
    return read()
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
function show(id: string | null = resultId) {
  window.history.replaceState(
    null,
    '',
    id === null ? '/scenarios/result' : `/scenarios/result?resultId=${encodeURIComponent(id)}`,
  )
  return render(
    <AppProviders>
      <PrototypeResultReport />
    </AppProviders>,
  )
}
beforeEach(() => {
  useSession.getState().signIn(
    {
      accessToken: 'result-token',
      refreshToken: 'refresh',
      user: { userId: 'usr_result', email: null, nickname: '사장님' },
    },
    false,
  )
  useSelectedBusiness.getState().select('biz_real')
})
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
  window.history.replaceState(null, '', '/')
})
describe('실제 결과의 공개 AI-06 연결', () => {
  it('성공 뒤 재조회가 404면 이전 설명·원인 금액·근거를 숨긴다', async () => {
    let missing = false
    stub(async () =>
      missing
        ? Response.json({ code: 'RESULT_NOT_FOUND', message: '결과 없음' }, { status: 404 })
        : Response.json(reply),
    )
    show()
    expect(await screen.findByText('서버가 확인한 위험 시점')).toBeVisible()
    missing = true
    await act(async () => {
      await queryClient.invalidateQueries({ queryKey: ['result-explanation'] })
    })
    expect(await screen.findByRole('button', { name: '결과 설명 다시 불러오기' })).toBeVisible()
    expect(screen.getByText('이 가게에서 확인할 수 있는 결과가 없어요.')).toBeVisible()
    expect(screen.queryByText('서버가 확인한 위험 시점')).not.toBeInTheDocument()
    expect(screen.queryByText('서버가 확인한 금액 설명')).not.toBeInTheDocument()
    expect(screen.queryByText('서버 원인')).not.toBeInTheDocument()
    expect(screen.queryByText('-123,456원')).not.toBeInTheDocument()
    expect(screen.queryByText('서버 가정')).not.toBeInTheDocument()
  })
  it('서비스의 null 필드 생략을 미제공으로 처리하고 원인 금액은 유지한다', async () => {
    const { when: _when, howMuch: _howMuch, whatIf: _whatIf, notice: _notice, ...wire } = reply
    const { scenarioVersion: _scenario, ...basis } = wire.basis
    stub(async () =>
      Response.json({
        ...wire,
        explanationStatus: 'UNAVAILABLE',
        basis,
        why: [{ label: '서버 원인', impactAmount: -123456, share: 1 }],
      }),
    )
    show()
    expect(await screen.findByText('-123,456원')).toBeVisible()
    expect(screen.queryByText('서버가 확인한 위험 시점')).not.toBeInTheDocument()
  })
  it('실제 ID의 설명만 조회하고 비교 샘플 수치를 섞지 않는다', async () => {
    const fetcher = stub()
    show()
    expect(await screen.findByText('서버가 확인한 위험 시점')).toBeVisible()
    expect(screen.getByText('서버 원인')).toBeVisible()
    expect(screen.queryByText(/방금 편집한 배치의 계산 결과가 아닙니다/)).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: '선택 월 비교' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /이 계획을 목표로 저장/ })).toBeDisabled()
    const call = fetcher.mock.calls.find(([url]) => String(url).includes('/explanation'))!
    expect(call[0]).toBe(
      `/api/v1/businesses/biz_real/stores/str_real/simulation-results/${resultId}/explanation`,
    )
    expect(new Headers(call[1]?.headers).get('Authorization')).toBe('Bearer result-token')
  })
  it.each(['DISCARDED', 'UNAVAILABLE'] as const)(
    '%s면 AI 문장을 숨기고 서버 원인 금액을 유지한다',
    async (status) => {
      stub(async () =>
        Response.json({ ...reply, explanationStatus: status, notice: '설명을 확인할 수 없어요.' }),
      )
      show()
      expect(await screen.findByText('설명을 확인할 수 없어요.')).toBeVisible()
      expect(screen.queryByText('서버가 확인한 위험 시점')).not.toBeInTheDocument()
      expect(screen.getByText('-123,456원')).toBeVisible()
    },
  )
  it.each([null, 'demo-result', ''])(
    '실제 ID가 없거나 잘못되면 설명 HTTP를 보내지 않는다: %s',
    async (id) => {
      const fetcher = stub()
      show(id)
      await act(async () => {})
      expect(fetcher.mock.calls.some(([url]) => String(url).includes('/explanation'))).toBe(false)
    },
  )
  it('다른 결과 응답은 거절하고 다시 조회한다', async () => {
    let mismatch = true
    const fetcher = stub(async () =>
      Response.json({ ...reply, resultId: mismatch ? otherId : resultId }),
    )
    show()
    const retry = await screen.findByRole('button', { name: '결과 설명 다시 불러오기' })
    expect(screen.queryByText('서버 원인')).not.toBeInTheDocument()
    mismatch = false
    await userEvent.click(retry)
    expect(await screen.findByText('서버 원인')).toBeVisible()
    await waitFor(() =>
      expect(
        fetcher.mock.calls.filter(([url]) => String(url).includes('/explanation')),
      ).toHaveLength(2),
    )
  })
  it('로그아웃 뒤 늦은 결과를 화면에 남기지 않는다', async () => {
    let resolve!: (response: Response) => void
    const fetcher = stub(
      () =>
        new Promise((r) => {
          resolve = r
        }),
    )
    show()
    await waitFor(() =>
      expect(fetcher.mock.calls.some(([url]) => String(url).includes('/explanation'))).toBe(true),
    )
    act(() => useSession.getState().clear())
    await act(async () => resolve(Response.json(reply)))
    expect(screen.queryByText('서버 원인')).not.toBeInTheDocument()
    expect(screen.getByText('로그인한 뒤 확인해 주세요.')).toBeVisible()
  })
  it('결과 주소가 바뀌면 이전 요청의 늦은 응답을 표시하지 않는다', async () => {
    let resolve!: (response: Response) => void
    let calls = 0
    const fetcher = stub(() =>
      ++calls === 1
        ? new Promise((r) => {
            resolve = r
          })
        : Promise.resolve(Response.json({ ...reply, resultId: otherId, when: '다른 결과 설명' })),
    )
    const view = show()
    await waitFor(() =>
      expect(fetcher.mock.calls.some(([url]) => String(url).includes('/explanation'))).toBe(true),
    )
    window.history.replaceState(null, '', `/scenarios/result?resultId=${otherId}`)
    view.rerender(
      <AppProviders>
        <PrototypeResultReport />
      </AppProviders>,
    )
    expect(await screen.findByText('다른 결과 설명')).toBeVisible()
    await act(async () => resolve(Response.json(reply)))
    expect(screen.queryByText('서버가 확인한 위험 시점')).not.toBeInTheDocument()
  })
})
