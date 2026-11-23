import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import '@/entities/prototype-data'
import '@/pages'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

// Spec 2026-09-26 C(진행 단계 표시) · D(선택형 음성 입력)
let client: QueryClient
const context = {
  retention: 'SESSION_ONLY',
  retentionNotice: '대화는 이 화면을 벗어나면 사라집니다.',
  basis: { twinVersion: 17, asOf: '2026-09-16T09:00:00+09:00', stale: false },
  capabilities: [],
  suggestedQuestions: ['최근 3개월 순현금흐름은 어때?'],
  externalSourcesAvailable: false,
  scenario: null,
}
const answer = {
  answer: '조회한 순현금흐름입니다.',
  answerStatus: 'VERIFIED',
  metrics: [],
  sources: [],
  basis: { twinVersion: 17 },
  warnings: [],
  limitations: [],
  followUpQuestions: [],
  elapsedMs: 340,
}

function setup(question?: () => Response | Promise<Response>) {
  const fetcher = vi.fn(async (input: RequestInfo | URL, _init?: RequestInit) => {
    const path = String(input)
    if (path === '/api/v1/businesses')
      return Response.json({
        content: [{ businessId: 'biz_a', primaryStoreId: 'str_a', name: 'A', role: 'OWNER' }],
      })
    if (path.endsWith('/context')) return Response.json(context)
    return question ? question() : Response.json(answer)
  })
  vi.stubGlobal('fetch', fetcher)
  render(
    <QueryClientProvider client={client}>
      <prototypeWindow.AiChat />
    </QueryClientProvider>,
  )
  return fetcher
}
const asked = (fetcher: ReturnType<typeof setup>) =>
  fetcher.mock.calls.filter(([path]) => String(path).endsWith('/questions'))
function gate() {
  let open!: (response: Response) => void
  const promise = new Promise<Response>((resolve) => (open = resolve))
  return { promise, open }
}
const steps = () =>
  Array.from(screen.getByRole('status').children, (row) => row.textContent?.replace('✓', ''))
const wait = (ms: number) => act(() => void vi.advanceTimersByTime(ms))
function type(value: string) {
  fireEvent.change(screen.getByRole('textbox', { name: 'AI에게 질문' }), { target: { value } })
}

class FakeRecognition {
  static last: FakeRecognition | null = null
  lang = ''
  interimResults = false
  continuous = true
  onresult: ((event: { results: { transcript: string }[][] }) => void) | null = null
  onerror: ((event: { error: string }) => void) | null = null
  onend: (() => void) | null = null
  start = vi.fn()
  // 브라우저처럼 멈추면 onend 가 온다.
  stop = vi.fn(() => this.onend?.())
  abort = vi.fn(() => this.onend?.())
  constructor() {
    FakeRecognition.last = this
  }
}
const heard = (transcript: string) =>
  act(() => FakeRecognition.last!.onresult!({ results: [[{ transcript }]] }))

beforeEach(() => {
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  useSession.getState().signIn(
    {
      accessToken: 'chat-access',
      refreshToken: 'chat-refresh',
      user: { userId: 'usr_a', nickname: '사장님', email: null },
    },
    false,
  )
  useSelectedBusiness.getState().select('biz_a')
  FakeRecognition.last = null
})
afterEach(() => {
  vi.useRealTimers()
  cleanup()
  client.clear()
  useSession.getState().clear()
  window.localStorage.clear()
  window.sessionStorage.clear()
  vi.unstubAllGlobals()
})

it('shows the waiting steps in order by elapsed time and ends them as soon as the answer arrives', async () => {
  const reply = gate()
  setup(() => reply.promise)
  await screen.findByText(context.suggestedQuestions[0]!)
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  type('이번 달 남는 돈이 얼마야?')
  fireEvent.click(screen.getByRole('button', { name: '물어보기' }))

  expect(screen.getByRole('status')).toHaveAttribute('aria-live', 'polite')
  expect(steps()).toEqual(['질문을 이해하고 있어요'])
  await wait(1999)
  expect(steps()).toHaveLength(1)
  await wait(1)
  expect(steps()).toEqual(['질문을 이해하고 있어요', '가게 자료를 확인하고 있어요'])
  await wait(3000)
  expect(steps().at(-1)).toBe('엔진으로 12개월을 계산하고 있어요')
  await wait(4000)
  // 질문 종류를 알 수 없으면 추정 단계는 건너뛴다.
  expect(steps()).toEqual([
    '질문을 이해하고 있어요',
    '가게 자료를 확인하고 있어요',
    '엔진으로 12개월을 계산하고 있어요',
    '답을 정리하고 있어요',
  ])

  await act(async () => reply.open(Response.json(answer)))
  vi.useRealTimers()
  expect(await screen.findByText(answer.answer)).toBeInTheDocument()
  expect(screen.queryByRole('status')).toBeNull()
  expect(screen.queryByText('답을 정리하고 있어요')).toBeNull()
})

it.each([
  ['언제 시작하면 제일 좋아?', '12가지 시작 달을 비교하고 있어요'],
  ['대출은 최대 얼마까지 받아도 돼?', '가능한 금액을 찾고 있어요'],
  ['알바를 한 명 뽑으면 괜찮아?', '지금 그대로와 비교하고 있어요'],
])('picks the extra step from the question "%s"', async (question, expected) => {
  setup(() => gate().promise)
  await screen.findByText(context.suggestedQuestions[0]!)
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  type(question)
  fireEvent.click(screen.getByRole('button', { name: '물어보기' }))
  await wait(9000)
  expect(steps().at(-1)).toBe(expected)
  await wait(4000)
  expect(steps().slice(-2)).toEqual([expected, '답을 정리하고 있어요'])
})

it('ends the steps when the question fails', async () => {
  setup(() => Response.json({ code: 'AI_UNAVAILABLE', message: 'AI 실패' }, { status: 503 }))
  await screen.findByText(context.suggestedQuestions[0]!)
  type('이번 달 남는 돈이 얼마야?')
  fireEvent.click(screen.getByRole('button', { name: '물어보기' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('지금은 AI 응답을 받을 수 없습니다')
  expect(screen.queryByRole('status')).toBeNull()
})

it('has no mic button when the browser has no speech recognition', async () => {
  setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  expect(screen.queryByRole('button', { name: /음성으로 입력|듣는 중/ })).toBeNull()
})

it('fills only the input box from speech and sends nothing until 물어보기 is clicked', async () => {
  vi.stubGlobal('webkitSpeechRecognition', FakeRecognition)
  const fetcher = setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  const input = screen.getByRole('textbox', { name: 'AI에게 질문' })
  fireEvent.click(screen.getByRole('button', { name: '음성으로 입력' }))

  const recognition = FakeRecognition.last!
  expect(recognition.start).toHaveBeenCalledTimes(1)
  expect([recognition.lang, recognition.interimResults, recognition.continuous]).toEqual([
    'ko-KR',
    true,
    false,
  ])
  const mic = screen.getByRole('button', { name: '듣는 중… 누르면 멈춰요' })
  expect(mic).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getByText('음성 인식은 브라우저가 처리해요.')).toBeInTheDocument()

  heard('이번 달')
  expect(input).toHaveValue('이번 달')
  heard('이번 달 남는 돈 얼마야')
  expect(input).toHaveValue('이번 달 남는 돈 얼마야')
  fireEvent.click(mic)
  expect(recognition.stop).toHaveBeenCalledTimes(1)
  expect(screen.getByRole('button', { name: '음성으로 입력' })).toHaveAttribute(
    'aria-pressed',
    'false',
  )
  expect(screen.queryByText('음성 인식은 브라우저가 처리해요.')).toBeNull()
  expect(asked(fetcher)).toHaveLength(0)

  fireEvent.click(screen.getByRole('button', { name: '물어보기' }))
  expect(await screen.findByText(answer.answer)).toBeInTheDocument()
  expect(asked(fetcher)).toHaveLength(1)
  expect(JSON.parse(String(asked(fetcher)[0]![1]?.body)).content).toBe('이번 달 남는 돈 얼마야')
})

it('appends speech to what is already typed', async () => {
  vi.stubGlobal('webkitSpeechRecognition', FakeRecognition)
  setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  type('알바를 한 명')
  fireEvent.click(screen.getByRole('button', { name: '음성으로 입력' }))
  heard('뽑으면 괜찮아')
  expect(screen.getByRole('textbox', { name: 'AI에게 질문' })).toHaveValue(
    '알바를 한 명 뽑으면 괜찮아',
  )
})

it('says the mic is unavailable on error and keeps the text input working', async () => {
  vi.stubGlobal('webkitSpeechRecognition', FakeRecognition)
  const fetcher = setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  fireEvent.click(screen.getByRole('button', { name: '음성으로 입력' }))
  act(() => FakeRecognition.last!.onerror!({ error: 'not-allowed' }))

  expect(screen.getByRole('alert')).toHaveTextContent('마이크를 쓸 수 없어요. 글로 물어봐 주세요.')
  expect(screen.getByRole('button', { name: '음성으로 입력' })).toHaveAttribute(
    'aria-pressed',
    'false',
  )
  type('이번 달 남는 돈이 얼마야?')
  fireEvent.keyDown(screen.getByRole('textbox', { name: 'AI에게 질문' }), { key: 'Enter' })
  expect(await screen.findByText(answer.answer)).toBeInTheDocument()
  expect(asked(fetcher)).toHaveLength(1)
})

it('stops listening when the screen goes away', async () => {
  vi.stubGlobal('webkitSpeechRecognition', FakeRecognition)
  setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  fireEvent.click(screen.getByRole('button', { name: '음성으로 입력' }))
  cleanup()
  expect(FakeRecognition.last!.abort).toHaveBeenCalledTimes(1)
})

it('disables the mic and stops listening while a question is pending', async () => {
  vi.stubGlobal('webkitSpeechRecognition', FakeRecognition)
  setup(() => gate().promise)
  await screen.findByText(context.suggestedQuestions[0]!)
  type('이번 달 남는 돈이 얼마야?')
  fireEvent.click(screen.getByRole('button', { name: '음성으로 입력' }))
  const recognition = FakeRecognition.last!
  fireEvent.click(screen.getByRole('button', { name: '물어보기' }))

  expect(recognition.abort).toHaveBeenCalled()
  expect(screen.getByRole('button', { name: '음성으로 입력' })).toBeDisabled()
  // 질문을 보낸 뒤 늦게 온 결과가 비워진 입력창을 다시 채우지 않는다.
  act(() => recognition.onresult?.({ results: [[{ transcript: '늦은 말' }]] }))
  expect(screen.getByRole('textbox', { name: 'AI에게 질문' })).toHaveValue('')
})
