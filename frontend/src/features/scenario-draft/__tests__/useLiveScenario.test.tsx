import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { apiFetch } from '@/shared/api'
import { useLiveScenario } from '../useLiveScenario'

/** 저장 경로가 실패했을 때 남긴 로그. 화면 문구와 별개로 원인이 추적 가능해야 한다 (NFR-024). */
function captureSaveLogs() {
  return vi.spyOn(console, 'error').mockImplementation(() => {})
}
const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const draft = {
  scenarioId: 'scn_1',
  name: '내 계획',
  status: 'DRAFT',
  scenarioVersion: 1,
  twinVersion: 3,
  horizonMonths: 12,
  cards: [],
  operatingPolicy: null,
}
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})
function wrapper() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: React.ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
}
it('resumes existing draft without POST and hides it immediately on scope change', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (init?.method === 'POST') throw Error('unexpected create')
      if (url.includes('biz_2')) return new Promise<Response>(() => {})
      return url.includes('?')
        ? Response.json({
            content: [{ scenarioId: 'scn_1' }],
            page: { totalElements: 1, totalPages: 1 },
          })
        : Response.json(draft, { headers: { ETag: '"1"' } })
    }),
  )
  const { result, rerender } = renderHook(
    ({ businessId }) => useLiveScenario({ ...scope, businessId }, 3, true),
    { wrapper: wrapper(), initialProps: { businessId: 'biz_1' } },
  )
  await waitFor(() => expect(result.current.draft?.scenarioId).toBe('scn_1'))
  rerender({ businessId: 'biz_2' })
  expect(result.current.draft).toBeUndefined()
})
it('retains one create key through uncertain retry and requires confirmed discard', async () => {
  const keys: string[] = []
  let attempts = 0
  let deleted = false
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'POST') {
        keys.push(new Headers(init.headers).get('Idempotency-Key')!)
        if (++attempts === 1) throw Error('network')
        return Response.json({ scenarioId: 'scn_1' })
      }
      if (init?.method === 'DELETE') {
        expect(new Headers(init.headers).get('If-Match')).toBe('"1"')
        deleted = true
        return new Response(null, { status: 204 })
      }
      return String(input).includes('?')
        ? Response.json({ content: [], page: { totalElements: 0, totalPages: 0 } })
        : Response.json(draft, { headers: { ETag: '"1"' } })
    }),
  )
  const { result } = renderHook(() => useLiveScenario(scope, 3, true), { wrapper: wrapper() })
  await waitFor(() => expect(result.current.loading).toBe(false))
  await act(async () => {
    await result.current.begin()
  })
  expect(result.current.error).toBeTruthy()
  await act(async () => {
    await result.current.begin()
  })
  expect(result.current.draft?.scenarioId).toBe('scn_1')
  expect(keys[0]).toBe(keys[1])
  await act(async () => {
    await result.current.discard(false)
  })
  expect(deleted).toBe(false)
  await act(async () => {
    await result.current.discard(true)
  })
  expect(deleted).toBe(true)
})

it('preserves a plan saved by another tab and reloads the draft after discard conflicts', async () => {
  let savedInOtherTab = false
  let deleted = false
  let creates = 0
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'POST') {
        creates++
        throw Error('must not create after conflict')
      }
      if (init?.method === 'DELETE') {
        if (new Headers(init.headers).get('If-Match') !== '"1"') {
          deleted = true
          return new Response(null, { status: 204 })
        }
        return Response.json(
          { code: 'VERSION_CONFLICT', message: 'changed', requestId: 'req_1' },
          { status: 409 },
        )
      }
      return String(input).includes('?')
        ? Response.json({
            content: savedInOtherTab ? [] : [{ scenarioId: 'scn_1' }],
            page: { totalElements: savedInOtherTab ? 0 : 1, totalPages: savedInOtherTab ? 0 : 1 },
          })
        : Response.json(draft, { headers: { ETag: '"1"' } })
    }),
  )
  const { result } = renderHook(() => useLiveScenario(scope, 3, true), { wrapper: wrapper() })
  await waitFor(() => expect(result.current.draft?.scenarioId).toBe('scn_1'))
  savedInOtherTab = true
  await act(async () => {
    expect(await result.current.discard(true)).toBe(false)
  })
  await waitFor(() => expect(result.current.draft).toBeUndefined())
  expect(deleted).toBe(false)
  expect(creates).toBe(0)
  expect(result.current.error).toBeTruthy()
})

// --- 저장 실패의 원인을 보이게 한다 (NFR-024 · NFR-016 · NFR-006/008) ---

/** 저장 한 번을 시도하는 공통 흐름. `respond` 가 PATCH 응답을 정한다. */
async function saveWith(respond: () => Response | Promise<Response>) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'PATCH') return respond()
      return String(input).includes('?')
        ? Response.json({
            content: [{ scenarioId: 'scn_1' }],
            page: { totalElements: 1, totalPages: 1 },
          })
        : Response.json(draft, { headers: { ETag: '"1"' } })
    }),
  )
  const view = renderHook(() => useLiveScenario(scope, 3, true), { wrapper: wrapper() })
  await waitFor(() => expect(view.result.current.draft?.scenarioId).toBe('scn_1'))
  await act(async () => {
    // 실제 저장 경로와 같은 클라이언트를 쓴다 — raw fetch 는 4xx 에 던지지 않아 ApiError 가 생기지 않는다.
    await view.result.current.save((_latest, signal) =>
      apiFetch('/x', { method: 'PATCH', body: '{}', signal }),
    )
  })
  return view
}

it('버전 충돌은 서버가 준 사유와 문의 번호를 그대로 보여준다', async () => {
  const logs = captureSaveLogs()
  const { result } = await saveWith(() =>
    Response.json(
      {
        code: 'VERSION_CONFLICT',
        message: '다른 곳에서 먼저 변경되었습니다. 새로고침 후 다시 시도해 주세요.',
        requestId: 'req_conflict',
      },
      { status: 409 },
    ),
  )
  expect(result.current.error).toContain('다른 곳에서 먼저 변경되었습니다')
  expect(result.current.error).toContain('req_conflict')
  expect(logs).toHaveBeenCalledWith('[scenario-draft] 초안 저장 실패', {
    status: 409,
    code: 'VERSION_CONFLICT',
    requestId: 'req_conflict',
  })
})

it('실행 월 오류는 버전 충돌과 다른 문구를 보여준다', async () => {
  captureSaveLogs()
  const { result } = await saveWith(() =>
    Response.json(
      {
        code: 'INVALID_EXECUTION_MONTHS',
        message: '실행 회차가 겹치거나 허용 기간을 벗어났습니다. 실행 월과 기간을 확인해 주세요.',
        requestId: 'req_months',
      },
      { status: 422 },
    ),
  )
  expect(result.current.error).toContain('실행 회차가 겹치거나')
  expect(result.current.error).not.toContain('다른 곳에서 먼저 변경')
})

it('네트워크 오류도 문구와 로그를 남긴다', async () => {
  const logs = captureSaveLogs()
  const { result } = await saveWith(() => {
    throw new TypeError('Failed to fetch')
  })
  expect(result.current.error).toBeTruthy()
  expect(logs).toHaveBeenCalledWith('[scenario-draft] 초안 저장 실패', { kind: 'TypeError' })
})

/**
 * 로그에 카드 제목·금액이 새지 않는다 (NFR-006 · NFR-008).
 *
 * 저장은 성공했지만 뒤따르는 상세 조회가 계약과 달라 Zod 가 던지는 상황을 만든다 —
 * 그 오류 메시지에는 받은 값(카드 제목·금액)이 섞인다. 통째로 찍으면 그대로 로그에 남는다.
 */
it('로그에 카드 제목과 금액을 남기지 않는다', async () => {
  const logs = captureSaveLogs()
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'PATCH') return Response.json({})
      if (String(input).includes('?'))
        return Response.json({
          content: [{ scenarioId: 'scn_1' }],
          page: { totalElements: 1, totalPages: 1 },
        })
      return Response.json(
        { ...draft, scenarioVersion: '커피머신 구매 30000000' },
        { headers: { ETag: '"1"' } },
      )
    }),
  )
  const { result } = renderHook(() => useLiveScenario(scope, 3, true), { wrapper: wrapper() })
  await waitFor(() => expect(result.current.loading).toBe(false))
  await act(async () => {
    await result.current.save((_latest, signal) =>
      apiFetch('/x', { method: 'PATCH', body: '{}', signal }),
    )
  })
  const printed = logs.mock.calls.map((call) => JSON.stringify(call)).join(' ')
  expect(printed).not.toContain('커피머신')
  expect(printed).not.toContain('30000000')
})

it('단계를 옮기면 이전 단계의 저장 실패 문구를 내린다', async () => {
  captureSaveLogs()
  const { result } = await saveWith(() =>
    Response.json({ code: 'VERSION_CONFLICT', message: '바뀌었어요', requestId: 'r' }, { status: 409 }),
  )
  expect(result.current.error).toBeTruthy()
  act(() => {
    result.current.dismiss()
  })
  expect(result.current.error).toBeNull()
})
