import { Fragment, useState } from 'react'
import { formatWon } from '@/shared/lib/money'
import { monthAt, monthLabel } from '@/features/dashboard/model'
import { manwon } from '@/features/twin/model'
import type { ReadScope } from '@/features/diagnostic-summary/api'
import { Chapter, EditButton } from './ReportSections'
import { ComparisonChart } from './ComparisonChart'
import type { SimulationReport } from './result-api'
import { readableLimitations } from './limitations'

/** 결과 화면 금액은 만원 단위로 반올림해 적고, 정확한 원 단위는 title 로 남긴다 (사용자 승인). */
function ManWon({ amount, signed = false }: { amount: number; signed?: boolean }) {
  return <span title={formatWon(amount)}>{(signed && amount > 0 ? '+' : '') + manwon(amount)}</span>
}
/** "2026-10-12" 를 "10월 12일" 로 적는다. 날짜 형식이 아니면 그대로 둔다. */
const dayLabel = (value: string) =>
  /^\d{4}-\d{2}-\d{2}/.test(value)
    ? `${Number(value.slice(5, 7))}월 ${Number(value.slice(8, 10))}일`
    : value

function frozenObservedCash(report?: SimulationReport) {
  if (!report) return null
  const { month, actualThrough, monthStartBalance, actualCashIn, actualCashOut } = report.currentMonthBasis
  const observedDate = actualThrough?.slice(0, 10)
  if (
    month !== report.basis.baseMonth ||
    !actualThrough ||
    !/^\d{4}-\d{2}-\d{2}(?:$|T)/.test(actualThrough) ||
    !observedDate ||
    observedDate.slice(0, 7) !== month ||
    observedDate > report.basis.baseDate ||
    !Number.isFinite(Date.parse(actualThrough)) ||
    new Date(observedDate).toISOString().slice(0, 10) !== observedDate ||
    ![monthStartBalance, actualCashIn, actualCashOut].every(Number.isSafeInteger)
  ) return null
  const total = BigInt(monthStartBalance!) + BigInt(actualCashIn!) - BigInt(actualCashOut!)
  return total >= BigInt(Number.MIN_SAFE_INTEGER) && total <= BigInt(Number.MAX_SAFE_INTEGER)
    ? Number(total)
    : null
}

export function ResultFinancialSections({
  report,
  reason,
  retry,
  fetching,
}: {
  report?: SimulationReport
  reason: string | null
  retry?: () => void
  fetching: boolean
  scope: ReadScope | null
  scopeKey: readonly unknown[]
}) {
  const [selectedMonth, setSelectedMonth] = useState('')
  const [showBaseline, setShowBaseline] = useState(false)
  const [showTable, setShowTable] = useState(false)
  const [showMonthDetails, setShowMonthDetails] = useState(false)
  const chosen =
    report?.scenarioMonthly.find(
      (m) => m.month === (selectedMonth || report.monthlyRisk.minimumMonthEndBalanceMonth),
    ) ?? report?.scenarioMonthly[0]
  const baseline = report?.baselineMonthly.find((m) => m.month === chosen?.month)
  const actual = report?.historicalActualMonthly.find(
    (m) => m.month === monthAt(chosen!.month, -12),
  )?.netCashFlow
  const goalLabels = {
    MET: '목표를 충족했어요.',
    TARGET_SHORTFALL:
      report?.operatingPolicy?.targetMetric === 'MONTH_NET_CASHFLOW'
        ? '그 달 순현금흐름이 남길 목표에 못 미친 달이 있어요.'
        : '월말 보유 목표에 미달하는 달이 있어요.',
    INFEASIBLE: '현금 부족 또는 실행 제약을 확인해 주세요.',
    NOT_EVALUABLE: '평가에 필요한 자료가 부족해요.',
  }
  const observedCash = frozenObservedCash(report)
  const values = [observedCash, report?.dailyRisk.minimumBalance, report?.summary.endingBalance]
  const notes = [
    observedCash == null
      ? '마지막 확인 잔액은 제공되지 않았어요.'
      : `${dayLabel(report!.currentMonthBasis.actualThrough!.slice(0, 10))}까지 확인된 현금 잔액 · 이 결과의 기준 자료`,
    report
      ? `${dayLabel(report.dailyRisk.minimumBalanceAt)} · 30일 일별 최저 잔액`
      : '일별 잔액 자료를 확인할 수 없어요.',
    report
      ? `${monthLabel(report.scenarioMonthly.at(-1)!.month)} · 월말 잔액`
      : '월별 잔액 자료를 확인할 수 없어요.',
  ]
  return (
    <>
      <header className="rc-intro">
        <div className="rc-verdict-row">
          <span
            className={`rc-verdict rc-tone-${!report ? 'neutral' : report.verdict.level === 'SAFE' ? 'positive' : report.verdict.level === 'CRITICAL' ? 'negative' : 'warning'}`}
          >
            {!report
              ? '판정 확인 불가'
              : { SAFE: '안전 범위', WARNING: '주의', CRITICAL: '현금 부족' }[report.verdict.level]}
          </span>
          <span className="rc-context">시뮬레이션 결과</span>
          <EditButton />
        </div>
        <h1>{report?.verdict.reason ?? '계산 결과를 확인해요'}</h1>
        <p>
          {report
            ? `${monthLabel(report.basis.baseMonth)} 기준 · ${report.resultKind === 'REEVALUATED' ? '재평가 결과' : '최종 결과'}`
            : '저장된 계산 결과를 확인하고 있어요.'}
        </p>
        {reason && (
          <div role={retry ? 'alert' : 'status'} className="rc-analysis-refresh">
            <p>{reason}</p>
            {retry && (
              <button className="rc-action" disabled={fetching} onClick={retry}>
                계산 결과 다시 불러오기
              </button>
            )}
          </div>
        )}
      </header>
      <section className="rc-section" aria-label="잔액과 운영 유형">
        <Chapter
          number="01"
          title="시뮬레이션 예측 · 통장은 이렇게 흘러갈 것 같아요"
          note="확정된 미래가 아니라, 고른 카드를 그대로 실행했을 때의 예측값이에요. 실제와 다를 수 있어요."
          right={<span className="rc-prediction-tag">예측값</span>}
        />
        <div className="rc-scenes-grid">
          <section className="rc-cash-scenes" aria-label="잔액 세 장면">
            {['마지막으로 확인한 통장 잔액', '가장 빠듯할 때 남을 돈', '1년 뒤 통장에 남을 돈'].map(
              (label, i) => (
                <Fragment key={label}>
                  {i > 0 && (
                    <span className="rc-cash-arrow" aria-hidden="true">
                      →
                    </span>
                  )}
                  <div
                    className={`rc-cash-card${i === 1 && report?.verdict.level !== 'SAFE' ? ' rc-cash-low' : ''}`}
                  >
                    <span>{label}</span>
                    <strong title={values[i] == null ? undefined : formatWon(values[i]!)}>
                      {values[i] == null ? '자료 없음' : manwon(values[i]!)}
                    </strong>
                    <p>{notes[i]}</p>
                  </div>
                </Fragment>
              ),
            )}
          </section>
          <section className="rc-fit" aria-label="운영 유형 적합도">
            <h3>운영 유형에 맞았나요</h3>
            <p>
              {report?.operatingPolicy
                ? report.operatingPolicy.profileType === 'KEEP_RESERVE'
                  ? '지키기형'
                  : '최고 매출형'
                : '선택한 운영 유형이 제공되지 않았어요.'}
            </p>
            <p>
              {report?.goalEvaluation
                ? goalLabels[report.goalEvaluation.status]
                : '유형 목표 평가가 제공되지 않았어요.'}
            </p>
            {report?.goalEvaluation && report.goalEvaluation.status !== 'NOT_EVALUABLE' && (
              <p>목표 미달 {report.goalEvaluation.shortfallMonthCount}개월</p>
            )}
          </section>
        </div>
      </section>
      <section className="rc-comparison" aria-label="월별 비교">
        <Chapter
          number="02"
          title="작년과 겹쳐 보기"
          note="붉은 선은 계획대로 할 때, 회색 선은 작년 기록이에요. 한 달간 들어온 돈에서 나간 돈을 뺀 금액(순현금흐름)을 비교해요."
          right={
            report && (
              <button
                className="rc-outline"
                type="button"
                aria-expanded={showTable}
                aria-controls="public-comparison-table"
                onClick={() => setShowTable((value) => !value)}
              >
                {showTable ? '표 접기' : '달마다 숫자로 보기'}
              </button>
            )
          }
        />
        <div className="rc-toolbar rc-toolbar-compact">
          <div className="rc-legends">
            <span className="rc-legend">
              <i className="rc-line-plan" />
              <b>이 계획대로 할 때 · 예측</b>
            </span>
            <span className="rc-legend">
              <i className="rc-line-actual" />
              <span>작년 같은 달 · 실제 기록</span>
            </span>
            {showBaseline && (
              <span className="rc-legend">
                <i className="rc-line-baseline" />
                <span>계획을 안 할 때 · 예측</span>
              </span>
            )}
          </div>
          {report && report.baselineMonthly.length === 12 && (
            <label className="rc-check">
              <input
                type="checkbox"
                checked={showBaseline}
                onChange={(e) => setShowBaseline(e.target.checked)}
              />{' '}
              기본 예상도 보기
            </label>
          )}
          <span className="rc-unit">단위: 만원</span>
        </div>
        {report && report.baselineMonthly.length === 12 ? (
          <ComparisonChart
            selectedMonth={chosen!.month}
            onSelect={setSelectedMonth}
            showBaseline={showBaseline}
            months={report.scenarioMonthly.map((m, i) => ({
              month: m.month,
              actual:
                report.historicalActualMonthly.find((a) => a.month === monthAt(m.month, -12))
                  ?.netCashFlow ?? null,
              plan: { ...m, inflow: m.cashIn, outflow: m.cashOut },
              baseline: {
                ...report.baselineMonthly[i]!,
                inflow: report.baselineMonthly[i]!.cashIn,
                outflow: report.baselineMonthly[i]!.cashOut,
              },
            }))}
          />
        ) : (
          <div
            className="rc-pending"
            style={{
              minHeight: 220,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            월별 비교 자료가 아직 제공되지 않았어요.
          </div>
        )}
        {report && (
          <>
            {report.historicalActualMonthly.every(month => month.netCashFlow == null) && (
              <p className="rc-chart-note">작년 실제 자료는 아직 제공되지 않았어요.</p>
            )}
            <section className="rc-month-detail" aria-label="선택 월 비교" aria-live="polite">
              <div className="rc-month-summary">
                <div className="rc-selected-heading">
                  <h3 aria-label={monthLabel(chosen!.month)}>{Number(chosen!.month.slice(5))}월</h3>
                  <span>순현금흐름</span>
                </div>
                <dl className="rc-month-totals">
                  <div>
                    <dt>작년 같은 달 · 실제</dt>
                    <dd className="rc-context-money">
                      {actual == null ? '자료 없음' : <ManWon amount={actual} />}
                    </dd>
                  </div>
                  <div>
                    <dt>이 계획대로 할 때 · 예측</dt>
                    <dd className="rc-plan-money">
                      <ManWon amount={chosen!.netCashFlow} />
                    </dd>
                  </div>
                  <div>
                    <dt>계획을 안 할 때 · 예측</dt>
                    <dd className="rc-context-money">
                      {baseline ? <ManWon amount={baseline.netCashFlow} /> : '자료 없음'}
                    </dd>
                  </div>
                  <div>
                    <dt>계획으로 달라지는 돈</dt>
                    <dd
                      className={
                        baseline && chosen!.netCashFlow < baseline.netCashFlow
                          ? 'df-negative'
                          : 'df-positive'
                      }
                    >
                      {baseline
                        ? <ManWon amount={chosen!.netCashFlow - baseline.netCashFlow} signed />
                        : '자료 없음'}
                    </dd>
                  </div>
                </dl>
                <button
                  type="button"
                  className="rc-month-toggle"
                  aria-label="이달 입출금 자세히 보기"
                  aria-expanded={showMonthDetails}
                  aria-controls="public-selected-month-flow"
                  onClick={() => setShowMonthDetails((value) => !value)}
                >
                  <svg viewBox="0 0 20 20" aria-hidden="true">
                    <path d="m5 7.5 5 5 5-5" />
                  </svg>
                </button>
              </div>
              {showMonthDetails && (
                <div className="rc-month-expanded" id="public-selected-month-flow">
                  <p>
                    계획 순현금흐름 {formatWon(chosen!.netCashFlow)} · 기본 예상{' '}
                    {baseline ? formatWon(baseline.netCashFlow) : '자료 없음'}
                  </p>
                  <p>계획 월말 잔액 {formatWon(chosen!.endingBalance)}</p>
                  <p>
                    {chosen!.revenue != null && chosen!.operatingExpense != null
                      ? `매출 ${formatWon(chosen!.revenue)} · 운영비 ${formatWon(chosen!.operatingExpense)}`
                      : '매출·운영비 손익 자료는 제공되지 않았어요.'}{' '}
                    순현금흐름과 손익은 다른 지표예요.
                  </p>
                </div>
              )}
            </section>
            {showTable && (
              <div className="rc-chart-scroll" id="public-comparison-table">
                <table className="rc-live-table" aria-label="월별 비교 수치">
                  <thead>
                    <tr>
                      <th scope="col">달</th>
                      <th scope="col">작년 같은 달 · 실제</th>
                      <th scope="col">이 계획대로 할 때 · 예측</th>
                      <th scope="col">계획을 안 할 때 · 예측</th>
                      <th scope="col">계획으로 달라지는 돈</th>
                    </tr>
                  </thead>
                  <tbody>
                    {report.scenarioMonthly.map((month) => {
                      const base = report.baselineMonthly.find((item) => item.month === month.month)
                      const past = report.historicalActualMonthly.find(
                        (item) => item.month === monthAt(month.month, -12),
                      )?.netCashFlow
                      return (
                        <tr
                          key={month.month}
                          className={chosen!.month === month.month ? 'is-selected' : undefined}
                        >
                          <th scope="row">
                            <button
                              type="button"
                              aria-label={`${monthLabel(month.month)} 선택`}
                              aria-pressed={chosen!.month === month.month}
                              onClick={() => setSelectedMonth(month.month)}
                            >
                              {Number(month.month.slice(5))}월
                            </button>
                          </th>
                          <td>{past == null ? '자료 없음' : <ManWon amount={past} />}</td>
                          <td>
                            <ManWon amount={month.netCashFlow} />
                          </td>
                          <td>{base ? <ManWon amount={base.netCashFlow} /> : '자료 없음'}</td>
                          <td>
                            {base
                              ? <ManWon amount={month.netCashFlow - base.netCashFlow} signed />
                              : '자료 없음'}
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
      </section>
    </>
  )
}

type MonthEnd = { month: string; endingBalance: number }
/** 지금 배치(회색)와 후보(초록) 월말 잔액 막대. 두 값 모두 Engine 저장값이다 (2026-09-28 Spec). */
function SuggestionBars({ current, candidate, reserve }: { current: MonthEnd[]; candidate: MonthEnd[]; reserve: number }) {
  const values = [...current, ...candidate].map((m) => m.endingBalance).concat(reserve, 0)
  const max = Math.max(...values),
    min = Math.min(...values)
  const y = (v: number) => 8 + ((max - v) / (max - min || 1)) * 124
  const slot = 480 / current.length,
    bar = slot * 0.36
  const bars = (v: number, x: number, fill: string) => (
    <rect x={x} y={Math.min(y(v), y(0))} width={bar} height={Math.abs(y(v) - y(0))} fill={fill} />
  )
  return (
    <>
      <p className="rc-unit">
        <span style={{ color: '#c9c4bc' }}>■</span> 지금 배치 · <span style={{ color: '#0e7a50' }}>■</span> 이 후보
      </p>
      <svg viewBox="0 0 480 150" width="100%" role="img" aria-label="지금 배치와 이 후보의 월말 잔액 비교">
        {[max, (max + min) / 2, min].map((v, i) => (
          <text key={i} x="478" y={y(v) - 3} textAnchor="end" fontSize="9" fill="#aaa69f">
            {manwon(v)}
          </text>
        ))}
        {current.map((m, i) => {
          const v = candidate[i]!.endingBalance
          return (
            <g key={m.month}>
              {bars(m.endingBalance, i * slot + slot / 2 - bar, '#c9c4bc')}
              {bars(v, i * slot + slot / 2, v < 0 ? '#e8442c' : v < reserve ? '#e0903a' : '#0e7a50')}
              {Number(m.month.slice(5)) % 2 === 0 && (
                <text x={i * slot + slot / 2} y="146" textAnchor="middle" fontSize="9" fill="#87817a">
                  {Number(m.month.slice(5))}월
                </text>
              )}
            </g>
          )
        })}
        <line x1="0" x2="480" y1={y(0)} y2={y(0)} stroke="#87817a" />
        <line x1="0" x2="480" y1={y(reserve)} y2={y(reserve)} stroke="#e0903a" strokeDasharray="3 4" />
      </svg>
    </>
  )
}

export function ResultSuggestions({ report }: { report?: SimulationReport }) {
  const [index, setIndex] = useState(0)
  const suggestions = report?.improvementSuggestions ?? []
  const suggestion = suggestions[Math.min(index, suggestions.length - 1)]
  const current = report?.scenarioMonthly ?? []
  const candidate = suggestion?.monthlyEndingBalances ?? []
  const comparable =
    current.length === 12 &&
    candidate.length === 12 &&
    current.every((m, i) => m.month === candidate[i]!.month)
  return (
    <section className="rc-improvement-panel" aria-label="Engine 개선 방법">
      <span className="rc-eyebrow">계산된 개선 방법</span>
      <h3>다른 후보 배치</h3>
      {suggestion ? (
        <>
          <p>{suggestion.change}</p>
          <p>
            후보 최저 잔액 {formatWon(suggestion.minimumBalance)} · 변화{' '}
            {formatWon(suggestion.minimumBalanceDelta)}
          </p>
          {comparable && report && (
            <SuggestionBars
              current={current}
              candidate={candidate}
              reserve={report.dailyRisk.minimumReserveAmount}
            />
          )}
          {[
            ...(suggestion.tradeoffs ?? []),
            ...suggestion.evidence,
            ...readableLimitations(suggestion.limitations),
          ].map(
            (v, i) => (
              <p key={i}>{v}</p>
            ),
          )}
          <p>
            {Math.min(index + 1, suggestions.length)} / {suggestions.length}
          </p>
          <button
            className="rc-action"
            onClick={() => setIndex((i) => (i + 1) % suggestions.length)}
            disabled={suggestions.length < 2}
          >
            다음 안 보여주기
          </button>
        </>
      ) : (
        <p>지금은 더 나은 배치를 찾지 못했어요.</p>
      )}
    </section>
  )
}
