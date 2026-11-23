import { useState } from 'react'
import { formatWon, formatWonDelta } from '@/shared/lib/money'
import { formatManWon } from '../dashboard/format'
import { monthAt, monthLabel } from '../dashboard/model'
import { PrototypeComparisonTable } from './PrototypeComparisonTable'
import { ComparisonChart } from './ComparisonChart'
import { ReportIntro, CashScenes, ReportCauses, ReportActions } from './ReportSections'
import { comparisonMonths } from './model'
import type { ComparisonSnapshot } from './model'

const range = (base: string) => `${base.replace('-', '.')}–${monthAt(base, 11).replace('-', '.')}`

export function ComparisonContent({
  data,
  embedded = false,
  onRetryAnalysis,
  analysisRefreshState,
  onEdit,
  hideTopEdit,
  onSave,
}: {
  data: ComparisonSnapshot
  embedded?: boolean
  onRetryAnalysis?: () => void
  analysisRefreshState?: 'loading' | 'error'
  onEdit?: () => void
  hideTopEdit?: boolean
  onSave?: () => void
}) {
  const months = comparisonMonths(data)
  const [selectedMonth, setSelectedMonth] = useState(data.plan.summary.minimumBalanceAt.slice(0, 7))
  const [showBaseline, setShowBaseline] = useState(false)
  const [showTable, setShowTable] = useState(false)
  const [showMonthDetails, setShowMonthDetails] = useState(false)
  const selected = months.find((m) => m.month === selectedMonth) ?? months[0]!
  const summary = data.plan.summary
  const cardsInMonth = (month: string) =>
    data.report
      ? data.report.schedule
          .filter((item) => item.month === month)
          .map((item) => item.label)
          .join(' · ') || '이 달에는 실행하는 카드가 없어요.'
      : '일정 정보가 아직 제공되지 않았어요.'
  return (
    <div className="rc-content">
      {!embedded && (
        <ol className="rc-steps" aria-label="시뮬레이션 단계">
          {['카드 고르기', '기간 정하기', '유형 정하기', '카드 배치하기', '결과 확인'].map(
            (label, i) => (
              <li key={label} aria-current={i === 4 ? 'step' : undefined}>
                <span aria-hidden="true">{i < 4 ? '✓' : '5'}</span>
                {label}
              </li>
            ),
          )}
        </ol>
      )}
      <ReportIntro data={data} onEdit={onEdit} hideTopEdit={hideTopEdit} />
      <CashScenes data={data} />
      <section className="rc-comparison" aria-labelledby="comparison-heading">
        <div className="rc-chapter">
          <span className="rc-chapter-number">02</span>
          <div>
            <h2 id="comparison-heading">작년과 겹쳐 보기</h2>
            <p>
              붉은 선은 계획대로 할 때, 회색 선은 작년 기록이에요. 한 달간 들어온 돈에서 나간 돈을
              뺀 금액(순현금흐름)을 비교해요.
            </p>
          </div>
          <button
            className="rc-outline"
            type="button"
            aria-expanded={showTable}
            aria-controls="comparison-table"
            onClick={() => setShowTable((v) => !v)}
          >
            {showTable ? '표 접기' : '달마다 숫자로 보기'}
          </button>
        </div>
        <div className="rc-toolbar">
          <div className="rc-legends">
            <span className="rc-legend">
              <i className="rc-line-plan" />
              <span>
                <b>현재 계획</b>
                <small>{range(data.plan.basis.baseMonth)} · 예측</small>
              </span>
            </span>
            <span className="rc-legend">
              <i className="rc-line-actual" />
              <span>
                <b>작년 같은 달</b>
                <small>{range(monthAt(data.plan.basis.baseMonth, -12))} · 실제 기록</small>
              </span>
            </span>
            {showBaseline && (
              <span className="rc-legend">
                <i className="rc-line-baseline" />
                <span>
                  <b>계획을 안 할 때</b>
                  <small>새 계획을 추가하지 않고 운영할 때</small>
                </span>
              </span>
            )}
          </div>
          <label className="rc-check">
            <input
              type="checkbox"
              checked={showBaseline}
              onChange={(e) => setShowBaseline(e.target.checked)}
            />
            계획을 안 할 때도 보기
          </label>
          <span className="rc-unit">단위: 만원</span>
        </div>
        <ComparisonChart
          months={months}
          selectedMonth={selected.month}
          onSelect={setSelectedMonth}
          showBaseline={showBaseline}
        />
        <section className="rc-month-detail" aria-label="선택 월 비교" aria-live="polite">
          <div className="rc-month-summary">
            <div className="rc-selected-heading">
              <h3 aria-label={monthLabel(selected.month)}>{Number(selected.month.slice(5))}월</h3>
              <span>{cardsInMonth(selected.month)}</span>
            </div>
            <dl className="rc-month-totals">
              <div>
                <dt>작년 같은 달 · 실제</dt>
                <dd className="rc-context-money">
                  {selected.actual === null ? '자료 없음' : formatManWon(selected.actual)}
                </dd>
              </div>
              <div>
                <dt>이 계획대로 할 때 · 예측</dt>
                <dd className="rc-plan-money">{formatManWon(selected.plan.netCashFlow)}</dd>
              </div>
              <div>
                <dt>계획을 안 할 때 · 예측</dt>
                <dd className="rc-context-money">{formatManWon(selected.baseline.netCashFlow)}</dd>
              </div>
              <div>
                <dt>계획으로 달라지는 돈</dt>
                <dd>{formatManWon(selected.delta, true)}</dd>
              </div>
            </dl>
            <button
              type="button"
              className="rc-month-toggle"
              aria-label="이달 입출금 자세히 보기"
              title={showMonthDetails ? '입출금 상세 접기' : '이달 입출금 자세히 보기'}
              aria-expanded={showMonthDetails}
              aria-controls="selected-month-flow"
              onClick={() => setShowMonthDetails((value) => !value)}
            >
              <svg viewBox="0 0 20 20" aria-hidden="true">
                <path d="m5 7.5 5 5 5-5" />
              </svg>
            </button>
          </div>
          {showMonthDetails && (
            <div className="rc-month-expanded" id="selected-month-flow">
              <p>
                {monthLabel(selected.actualMonth)} 실제 기록과 {monthLabel(selected.month)} 예측을
                비교해요. ‘계획을 안 할 때’는 새 계획을 추가하지 않고 운영할 때예요. ‘계획으로
                달라지는 돈’은 계획을 실행할 때와 실행하지 않을 때의 차이예요.
              </p>
              <dl className="rc-flow-detail">
                <div>
                  <dt>이달 들어올 돈</dt>
                  <dd>{formatWon(selected.plan.inflow)}</dd>
                </div>
                <div>
                  <dt>이달 나갈 돈</dt>
                  <dd>{formatWon(selected.plan.outflow)}</dd>
                </div>
                <div>
                  <dt>월말 통장에 남을 돈</dt>
                  <dd>{formatWon(selected.plan.endingBalance)}</dd>
                </div>
              </dl>
            </div>
          )}
        </section>
        {showTable && (
          <PrototypeComparisonTable
            data={data}
            selectedMonthIndex={months.indexOf(selected)}
            onSelectMonth={(index) => setSelectedMonth(months[index]!.month)}
          />
        )}
      </section>
      <ReportCauses
        data={data}
        onRetryAnalysis={onRetryAnalysis}
        analysisRefreshState={analysisRefreshState}
      />
      <ReportActions data={data} onEdit={onEdit} onRetryAnalysis={onRetryAnalysis} onSave={onSave} />
      <details className="rc-basis">
        <summary>돈이 부족해지는 시점과 상세 금액 보기</summary>
        <section aria-label="위험 지표" className="rc-risk-grid">
          <div>
            <span>1년간 들어올 돈 − 나갈 돈</span>
            <strong>{formatManWon(summary.annualNetCashFlow)}</strong>
            <small>월평균 {formatWon(summary.averageMonthlyNetCashFlow)}</small>
          </div>
          <div>
            <span>계획으로 달라지는 돈 · 1년</span>
            <strong>{formatWonDelta(data.annualNetCashFlowDelta)}</strong>
            <small>계획을 실행할 때 − 실행하지 않을 때</small>
          </div>
          <div>
            <span>
              {summary.riskResolution === 'DAILY'
                ? '가장 빠듯할 때 남을 돈'
                : '월말에 가장 적게 남을 돈'}
            </span>
            <strong>{formatWon(summary.minimumBalance)}</strong>
            <small>
              {summary.minimumBalanceAt} ·{' '}
              {summary.riskResolution === 'DAILY' ? '이날의 예상 잔액' : '이달 말의 예상 잔액'}
            </small>
          </div>
          <div>
            <span>들어올 돈보다 나갈 돈이 많은 달</span>
            <strong>{summary.negativeMonthCount}개월</strong>
            <small>통장에 돈이 부족하다는 뜻은 아니에요</small>
          </div>
          <div>
            <span>
              {summary.riskResolution === 'DAILY'
                ? '돈이 처음 부족해질 날'
                : '월말에 돈이 처음 부족해질 달'}
            </span>
            <strong>{summary.firstCashGapAt ?? '예상한 기간에는 없어요'}</strong>
            <small>잔액이 0원 아래로 내려가는지 확인해요</small>
          </div>
          <div>
            <span>월말에 남겨둘 목표 금액이 모자라는 달</span>
            <strong>{summary.reserveBreachMonthCount}개월</strong>
            <small>목표보다 적어도 통장 잔액은 남아 있을 수 있어요</small>
          </div>
        </section>
        {summary.riskResolution === 'MONTHLY' && (
          <p>월말 자료 기준이므로 월중 자금 부족 여부는 별도 확인이 필요합니다.</p>
        )}
        <ul>
          {data.limitations.map((note) => (
            <li key={note}>{note}</li>
          ))}
        </ul>
        <p>
          계산한 시각 {data.asOf} · 시작 월 {data.plan.basis.baseMonth}
        </p>
      </details>
    </div>
  )
}
