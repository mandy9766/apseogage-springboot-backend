import { useQuery } from '@tanstack/react-query'
import { loadDiagnosticSummary, type DiagnosticSummaryResponse, type SummaryPeriod } from './api'

type Scope = { userId: string; businessId: string; storeId: string }
type Key = readonly [
  string,
  string,
  string,
  string,
  number | undefined,
  SummaryPeriod,
  string | null,
]

/* 스켈레톤과 문장이 같은 높이를 쓴다 — 불러오는 동안과 다 불러온 뒤 아래 숫자가 밀리지 않는다. */
const MIN_HEIGHT = 72

/**
 * 돈 흐름(선택한 달)·요약 리포트(최근 1년) 아래 붙는 AI 요약 (Spec 2026-09-26 §A·§B).
 *
 * - 같은 Twin 버전·기간이면 요약이 바뀌지 않는다 (서버 캐시) — `staleTime: Infinity`.
 * - 달을 바꾸는 동안 앞 달 문장을 흐리게 남긴다. 같은 가게·버전일 때만이다 — 다른 가게의 문장을 잠깐이라도
 *   보이지 않는다.
 * - 문장은 `VERIFIED` 이고 화면과 같은 Twin 버전일 때만 보인다. 폐기·미제공·오류면 아무것도 덧붙이지
 *   않는다 — 수치는 이미 화면에 있고, 오류 문구가 달마다 깜빡이는 것이 더 나쁘다 (FR-AI-013).
 */
export function TwinAiSummary({
  scope,
  twinVersion,
  period,
  month,
}: {
  scope?: Scope
  twinVersion?: number | null
  period: SummaryPeriod
  month?: string
}) {
  const version = twinVersion ?? undefined
  const key: Key = [
    'diagnostic-summary',
    scope?.userId ?? '',
    scope?.businessId ?? '',
    scope?.storeId ?? '',
    version,
    period,
    period === 'YEAR' ? null : (month ?? null),
  ]
  const query = useQuery({
    queryKey: key,
    queryFn: ({ signal }) =>
      loadDiagnosticSummary(scope!, signal, period === 'MONTH' ? month : undefined, period),
    enabled: !!scope && version != null && (period === 'YEAR' || !!month),
    staleTime: Infinity,
    retry: false,
    refetchOnWindowFocus: false,
    // 앞 달 내용을 두되 같은 사용자·가게·버전·기간일 때만 (앞의 6칸이 같을 때).
    placeholderData: (previous: DiagnosticSummaryResponse | undefined, previousQuery) =>
      previousQuery && key.slice(0, 6).every((part, i) => previousQuery.queryKey[i] === part)
        ? previous
        : undefined,
  })
  if (query.isPending && query.fetchStatus !== 'idle')
    return (
      <div
        role="status"
        aria-label="AI 요약을 불러오고 있어요"
        style={{ minHeight: MIN_HEIGHT, borderRadius: 8, background: 'var(--ivory-100)' }}
      />
    )
  const data = query.isError ? undefined : query.data
  if (
    !data ||
    data.summaryStatus !== 'VERIFIED' ||
    data.verification.mismatchCount !== 0 ||
    data.basis.twinVersion !== version ||
    !data.headline
  )
    return null
  return (
    <section
      aria-label={period === 'YEAR' ? '최근 1년 AI 요약' : 'AI 월 요약'}
      aria-busy={query.isPlaceholderData}
      style={{
        minHeight: MIN_HEIGHT,
        display: 'flex',
        flexDirection: 'column',
        gap: 6,
        opacity: query.isPlaceholderData ? 0.5 : 1,
        transition: 'opacity .15s',
      }}
    >
      <strong style={{ font: '700 17px/1.5 var(--font-ui)', color: 'var(--text-title)' }}>
        {data.headline}
      </strong>
      {data.body?.map((line, index) => (
        <p
          key={index}
          style={{
            margin: 0,
            font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)',
            color: 'var(--text-muted)',
          }}
        >
          {line}
        </p>
      ))}
    </section>
  )
}
