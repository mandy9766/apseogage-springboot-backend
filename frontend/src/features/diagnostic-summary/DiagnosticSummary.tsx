import { useQuery } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { displayTime, loadDiagnosticSummary, metricValue } from './api'
import { useReadScope } from './scope'

/** The final prototype's existing one-line diagnosis block; no chart data comes from this API. */
export function DiagnosticSummary({
  previewCharts = true,
  month,
}: {
  previewCharts?: boolean
  month?: string
}) {
  const context = useReadScope()
  const scope = context.scope
  const query = useQuery({
    queryKey: ['diagnostic-summary', ...context.key, month ?? 'current'],
    queryFn: ({ signal }) => loadDiagnosticSummary(scope!, signal, month),
    enabled: !!scope,
    retry: false,
    refetchOnWindowFocus: false,
  })
  // React Query retains cached data after a failed background read. A failed scope/readback
  // must not leave its previous verified figures visible beside the current error.
  const data = scope && !query.isError ? query.data : undefined
  const verified = data?.summaryStatus === 'VERIFIED' && data.verification.mismatchCount === 0
  const error =
    query.error instanceof ApiError && query.error.body.code === 'TWIN_NOT_READY'
      ? '아직 진단에 필요한 가게 자료가 준비되지 않았어요.'
      : '진단 요약을 불러오지 못했어요.'
  const retry =
    context.retryScope ??
    (scope && query.isError
      ? () => {
          void query.refetch()
        }
      : undefined)
  return (
    <section
      aria-label="한 줄 진단"
      style={{
        display: 'flex',
        alignItems: 'flex-start',
        gap: 20,
        paddingBottom: 30,
        borderBottom: '1px solid var(--line)',
      }}
    >
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 10 }}>
        <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
          <span style={{ width: 5, height: 5, borderRadius: 3, background: 'var(--brand)' }} />
          <span
            style={{
              font: 'var(--fw-bold) 12px/1 var(--font-ui)',
              color: 'var(--brand)',
              letterSpacing: '.04em',
            }}
          >
            {data
              ? `${data.month.slice(0, 4)}년 ${Number(data.month.slice(5))}월 분석 요약`
              : '내 가게 분석 요약'}
          </span>
        </span>
        <div role={scope && query.isError ? 'alert' : undefined}>
          <div
            style={{
              font: '700 26px/1.5 var(--font-ui)',
              color: 'var(--text-title)',
              letterSpacing: '-.01em',
              textWrap: 'pretty',
            }}
          >
            {context.reason ??
              (query.isError
                ? error
                : data
                  ? verified
                    ? (data.headline ?? '요약 문장이 제공되지 않았어요.')
                    : (data.notice ?? '진단 설명이 아직 제공되지 않았어요.')
                  : '가게의 진단 요약을 불러오고 있어요.')}
          </div>
        </div>
        {data && (
          <div
            style={{
              font: 'var(--fw-regular) var(--fs-sm)/1.75 var(--font-ui)',
              color: 'var(--text-muted)',
              textWrap: 'pretty',
            }}
          >
            {verified &&
              data.body?.map((line, index) => (
                <p key={index} style={{ margin: 0 }}>
                  {line}
                </p>
              ))}
            {verified && data.notice && <p style={{ margin: 0 }}>{data.notice}</p>}
            <details>
              <summary>진단에 사용한 자료와 기준</summary>
              <p>
                자료 기준 {displayTime(data.basis.asOf)} · 마지막 수집{' '}
                {displayTime(data.basis.sourceSyncedAt)}
              </p>
              {data.basis.stale && <p>새 자료가 있어요. 이전 자료로 작성한 진단이에요.</p>}
              <p>
                미분류 거래 {data.coverage.unclassifiedTransactionCount}건 · 미대사 정산{' '}
                {data.coverage.unmatchedSettlementCount}건
              </p>
              {data.metrics.length > 0 && (
                <dl style={{ margin: '8px 0' }}>
                  {data.metrics.map((metric, index) => (
                    <div key={index} style={{ display: 'flex', gap: 12, flexWrap: 'wrap' }}>
                      <dt>{metric.label}</dt>
                      <dd style={{ margin: 0 }}>{metricValue(metric)}</dd>
                      <span>
                        {metric.period.from} ~ {metric.period.to}
                      </span>
                    </div>
                  ))}
                </dl>
              )}
              {data.limitations.map((line, index) => (
                <p key={index}>{line}</p>
              ))}
            </details>
          </div>
        )}
        {retry && (
          <button
            type="button"
            onClick={retry}
            disabled={query.isFetching}
            style={{
              alignSelf: 'flex-start',
              font: 'inherit',
              cursor: 'pointer',
              padding: '8px 12px',
              border: '1px solid var(--line)',
              background: 'var(--white)',
            }}
          >
            진단 요약 다시 불러오기
          </button>
        )}
        <small
          style={{
            font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)',
            color: 'var(--text-muted)',
          }}
        >
          {previewCharts
            ? '아래 돈 흐름·매출 차트는 화면 확인용 예시이며, 이 진단의 근거가 아니에요.'
            : '이 AI 요약은 위에 표시된 기준 월과 자료를 사용해요. 아래 거래 자료의 기간·기준과 구분해 확인해 주세요.'}
        </small>
      </div>
    </section>
  )
}
