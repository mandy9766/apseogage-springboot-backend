import { useQuery } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { formatWon } from '@/shared/lib/money'
import { useReadScope } from '@/features/diagnostic-summary/scope'
import { isPublicResultId, loadResultExplanation } from './explanation-api'
import { Chapter } from './ReportSections'
import { loadSimulationReport } from './result-api'
import { ResultFinancialSections, ResultSuggestions } from './PublicResultSections'
import styles from './ResultReport.module.css'
import { ResultSaveAction } from './ResultSaveAction'
import '../dashboard/dashboard.css'
import './comparison.css'
import './analysis.css'

/** Stored SIM-02/03 facts and AI-06 explanation are independent queries in the existing report. */
export function PublicResultReport({ resultId }: { resultId: string }) {
  const context = useReadScope()
  const scope = context.scope
  const validId = isPublicResultId(resultId)
  const resultQuery = useQuery({
    queryKey: ['simulation-result', ...context.key, resultId],
    queryFn: ({ signal }) => loadSimulationReport(scope!, resultId, signal),
    enabled: !!scope && validId,
    retry: false,
    refetchOnWindowFocus: false,
  })
  const report = validId && scope && !resultQuery.isError ? resultQuery.data : undefined
  const contributionScale = Math.max(
    1,
    ...(report?.causeContributions ?? []).map((c) => Math.abs(c.impactAmount)),
  )
  const resultError = resultQuery.error instanceof ApiError ? resultQuery.error : null
  const resultReason =
    !validId || context.reason
      ? null
      : resultQuery.isError
        ? resultError?.status === 404
          ? '이 가게의 계산 결과를 찾을 수 없어요.'
          : '계산 결과를 불러오지 못했어요.'
        : !report
          ? '계산 결과를 불러오고 있어요.'
          : null
  const resultRetry =
    scope && validId && resultQuery.isError
      ? () => {
          void resultQuery.refetch()
        }
      : undefined
  const query = useQuery({
    queryKey: ['result-explanation', ...context.key, resultId],
    queryFn: ({ signal }) => loadResultExplanation(scope!, resultId, signal),
    enabled: !!scope && validId,
    retry: false,
    refetchOnWindowFocus: false,
  })
  // Failed revalidation can mean the result is no longer accessible; hide cached facts too.
  const data = validId && scope && !query.isError ? query.data : undefined
  const verified = data?.explanationStatus === 'VERIFIED' && data.verification.mismatchCount === 0
  const apiError = query.error instanceof ApiError ? query.error : null
  const reason = !validId
    ? '결과 주소를 확인해 주세요.'
    : (context.reason ??
      (query.isError
        ? apiError?.status === 404
          ? '이 가게에서 확인할 수 있는 결과가 없어요.'
          : apiError?.body.code === 'EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW'
            ? '미리보기 결과에는 설명이 제공되지 않아요.'
            : '결과 설명을 불러오지 못했어요.'
        : !data
          ? '결과 설명을 불러오고 있어요.'
          : null))
  const retry =
    context.retryScope ??
    (scope && validId && query.isError
      ? () => {
          void query.refetch()
        }
      : undefined)
  return (
    <div className={`df-app ${styles.root}`}>
      <div className="rc-content">
        <ResultFinancialSections
          report={report}
          reason={resultReason}
          retry={resultRetry}
          fetching={resultQuery.isFetching}
          scope={scope}
          scopeKey={context.key}
        />
        <section className="rc-section" aria-label="결과 설명">
          <Chapter number="03" title="왜 이렇게 됐고, 어떻게 개선하면 좋을까?" />
          {reason && (
            <div
              className="rc-analysis-refresh"
              role={query.isError || !validId ? 'alert' : 'status'}
            >
              <p>{reason}</p>
              {retry && (
                <button
                  className="rc-action"
                  type="button"
                  onClick={retry}
                  disabled={query.isFetching}
                >
                  결과 설명 다시 불러오기
                </button>
              )}
            </div>
          )}
          <div className="rc-causes-grid">
            <section className="rc-cause-panel" aria-label="위험 원인">
              <span className="rc-eyebrow">계산 결과 설명</span>
              <h3>무엇 때문에 달라졌나요?</h3>
              {data ? (
                <>
                  {verified && (
                    <>
                      {data.when && <p>{data.when}</p>}
                      {data.howMuch && <p>{data.howMuch}</p>}
                      {report && data.whatIf && <p>{data.whatIf}</p>}
                    </>
                  )}
                  {data.notice && <p>{data.notice}</p>}
                  {!verified && !data.notice && <p>검증된 설명이 아직 제공되지 않았어요.</p>}
                  {data.why.length ? (
                    <dl>
                      {data.why.map((cause, index) => (
                        <div key={index}>
                          <dt>{cause.label}</dt>
                          <dd>{formatWon(cause.impactAmount)}</dd>
                        </div>
                      ))}
                    </dl>
                  ) : (
                    <p>원인별 계산 근거가 아직 제공되지 않았어요.</p>
                  )}
                </>
              ) : (
                <p>설명이 도착하면 계산한 근거를 함께 보여드려요.</p>
              )}
            </section>
            {report ? (
              <ResultSuggestions key={resultId} report={report} />
            ) : (
              <section className="rc-improvement-panel" aria-label="개선 방법">
                <span className="rc-eyebrow">개선 방법</span>
                <h3>다른 후보 배치</h3>
                <p>
                  {verified && data?.whatIf
                    ? data.whatIf
                    : '검증된 개선안이 아직 제공되지 않았어요.'}
                </p>
                <button className="rc-action" disabled type="button">
                  개선안 확인
                </button>
              </section>
            )}
          </div>
          <section className="rc-contributions" aria-label="카드별 영향">
            <div className="rc-contribution-heading">
              <div>
                <h3>어느 카드 때문에 이렇게 됐나</h3>
                <p>
                  {report?.causeContributions.length
                    ? '카드마다 1년 동안 통장에 주는 영향이에요.'
                    : '카드별로 얼마나 달라지는지 아직 확인할 수 없어요.'}
                </p>
              </div>
            </div>
            {report?.causeContributions.length ? (
              <div>
                {report.causeContributions.map((cause, index) => (
                  <div className="rc-contribution-row" key={index}>
                    <span className="rc-contribution-icon" aria-hidden="true">
                      ↗
                    </span>
                    <b>{cause.label}</b>
                    <div className="rc-diverging" aria-hidden="true">
                      <span>
                        {cause.impactAmount < 0 && (
                          <i
                            style={{
                              width: `${(Math.abs(cause.impactAmount) / contributionScale) * 100}%`,
                            }}
                          />
                        )}
                      </span>
                      <span>
                        {cause.impactAmount > 0 && (
                          <i
                            style={{ width: `${(cause.impactAmount / contributionScale) * 100}%` }}
                          />
                        )}
                      </span>
                    </div>
                    <strong
                      className={
                        cause.impactAmount < 0
                          ? 'df-negative'
                          : cause.impactAmount > 0
                            ? 'df-positive'
                            : ''
                      }
                    >
                      {formatWon(cause.impactAmount)}
                    </strong>
                    <small>이 카드로 달라지는 돈</small>
                  </div>
                ))}
              </div>
            ) : null}
          </section>
        </section>
        <footer className="rc-report-footer rc-report-footer-save-only">
          {scope && report?.scenarioId && report.resultKind === 'FINAL' ? (
            <ResultSaveAction
              key={[...context.key, resultId].join(':')}
              scope={scope}
              scenarioId={report.scenarioId}
              resultId={resultId}
              scenarioVersion={report.basis.scenarioVersion}
            />
          ) : (
            <button className="rc-action rc-primary" type="button" disabled>
              이 계획을 목표로 저장
            </button>
          )}
        </footer>
      </div>
    </div>
  )
}
