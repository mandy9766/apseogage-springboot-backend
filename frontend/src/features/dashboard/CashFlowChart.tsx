import { useState } from 'react'
import { formatWon, formatWonDelta } from '@/shared/lib/money'
import { createChartMonths, monthLabel } from './model'
import type { CashFlowChartData } from './model'

/**
 * 점 위 숫자 — 만원 단위 정수로 반올림한다 (축 눈금과 같은 방식). "177.3461" 처럼 소수 만원을
 * 그대로 적으면 읽을 수 없다. 원 단위 정확값은 아래 월 버튼·표에서 보인다. 표시 변환일 뿐이다.
 */
const manLabel = (won: number) => (Math.round(won / 10_000) || 0).toLocaleString('ko-KR')

type Props = {
  data: CashFlowChartData
  selectedMonth?: string | null
  onSelectMonth?: (month: string) => void
}

export function CashFlowChart({ data, selectedMonth, onSelectMonth }: Props) {
  const [view, setView] = useState<'compare' | 'forecast'>('compare')
  const [localMonth, setLocalMonth] = useState<string | null>(null)
  const months = createChartMonths(data)
  const selected = months.find((month) => month.month === (selectedMonth ?? localMonth))
  const select = (month: string) => {
    setLocalMonth(month)
    onSelectMonth?.(month)
  }
  const values = months.flatMap((m) =>
    view === 'compare' && m.actual !== null ? [m.netCashFlow, m.actual] : [m.netCashFlow],
  )
  // Match the prototype's 1000 × 320 SVG, 18% breathing room and five grid lines.
  // This is display geometry only, not a cash-flow or forecast calculation.
  const min = Math.min(0, ...values),
    max = Math.max(0, ...values)
  const padding = (max - min) * 0.18 || 1_000_000
  const hi = max + padding,
    lo = min - padding
  const x = (index: number) => 66 + (index * 918) / 11
  const y = (value: number) => 18 + ((hi - value) / (hi - lo)) * 268
  const ticks = Array.from({ length: 5 }, (_, index) => lo + ((hi - lo) * index) / 4)
  const line = (key: 'actual' | 'netCashFlow') => {
    let connected = false
    return months
      .map((month, index) => {
        const value = month[key]
        if (value === null) {
          connected = false
          return ''
        }
        const part = (connected ? 'L' : 'M') + x(index) + ',' + y(value)
        connected = true
        return part
      })
      .join(' ')
  }
  const baseline = data.result.type === 'BASELINE'
  const forecastLabel = baseline ? '기본 예상 · 앞으로 1년' : '계획 적용 · 앞으로 1년 예상'
  const title =
    view === 'compare'
      ? '비교 보기 · 지난 실적과 앞으로의 예상'
      : '전망 보기 · 앞으로의 예상 순현금흐름'

  return (
    <section className="df-chart-card" aria-labelledby="cashflow-title">
      <div className="df-chart-heading">
        <h2 id="cashflow-title">
          {view === 'compare'
            ? '지난 1년과 앞으로 1년, 나란히 보기'
            : '앞으로 1년, 예상되는 돈 흐름'}
        </h2>
        <p>
          {view === 'compare'
            ? '회색은 지난 1년 실제 기록이고, 검정은 ' +
              (baseline ? '기본 예상' : '이 계획을 적용했을 때의 앞으로 1년 예상') +
              '이에요.'
            : '막대는 앞으로 1년의 예상 순현금흐름이에요. 0원 아래는 유출이 유입보다 많은 달이에요.'}
        </p>
      </div>
      <div className="df-chart-toolbar">
        <span>월별 순현금흐름 · 단위: 만원</span>
        <div className="df-segmented" role="group" aria-label="차트 보기">
          <button
            type="button"
            aria-pressed={view === 'compare'}
            onClick={() => setView('compare')}
          >
            비교 보기
          </button>
          <button
            type="button"
            aria-pressed={view === 'forecast'}
            onClick={() => setView('forecast')}
          >
            전망 보기
          </button>
        </div>
      </div>
      <div className="df-chart-scroll">
        <div className="df-chart-plot">
          <svg className="df-chart-svg" viewBox="0 0 1000 320" role="img" aria-label={title}>
            <title>{title}</title>
            <desc>
              12개 월을 같은 축에 표시합니다. 아래 월 버튼으로 정확한 원 단위 금액을 확인할 수
              있습니다.
            </desc>
            {ticks.map((value, index) => (
              <g key={index}>
                <line x1="66" x2="984" y1={y(value)} y2={y(value)} stroke="#f0ede7" />
                <text x="58" y={y(value) + 4} textAnchor="end" fill="#6e6a63" fontSize="11">
                  {Math.round(value / 10_000).toLocaleString('ko-KR')}
                </text>
              </g>
            ))}
            <line x1="66" x2="984" y1={y(0)} y2={y(0)} stroke="#8a857e" strokeDasharray="5 4" />
            {view === 'compare' ? (
              <>
                <path
                  d={line('actual')}
                  fill="none"
                  stroke="#9a9791"
                  strokeWidth="2.5"
                  strokeLinejoin="round"
                  strokeLinecap="round"
                />
                <path
                  d={line('netCashFlow')}
                  fill="none"
                  stroke="#171514"
                  strokeWidth="2.5"
                  strokeLinejoin="round"
                  strokeLinecap="round"
                />
                {months.map((month, index) => (
                  <g key={month.month}>
                    {month.actual !== null && (
                      <>
                        <circle
                          cx={x(index)}
                          cy={y(month.actual)}
                          r="3.5"
                          fill="white"
                          stroke="#9a9791"
                          strokeWidth="2"
                        />
                        <text
                          x={x(index)}
                          y={y(month.actual) + 18}
                          textAnchor="middle"
                          fill="#9a9791"
                          fontSize="10"
                          fontWeight="700"
                        >
                          {manLabel(month.actual)}
                        </text>
                      </>
                    )}
                    <circle
                      cx={x(index)}
                      cy={y(month.netCashFlow)}
                      r="3.5"
                      fill="white"
                      stroke="#171514"
                      strokeWidth="2"
                    />
                    <text
                      x={x(index)}
                      y={y(month.netCashFlow) - 12}
                      textAnchor="middle"
                      fill="#171514"
                      fontSize="10"
                      fontWeight="700"
                    >
                      {manLabel(month.netCashFlow)}
                    </text>
                  </g>
                ))}
              </>
            ) : (
              months.map((month, index) => {
                const height = Math.max(2, Math.abs(y(month.netCashFlow) - y(0)))
                const top =
                  month.netCashFlow > 0
                    ? y(0) - height
                    : month.netCashFlow < 0
                      ? y(0)
                      : y(0) - height / 2
                return (
                  <g key={month.month}>
                    <rect
                      x={x(index) - 14}
                      y={top}
                      width="28"
                      height={height}
                      rx="2"
                      fill={
                        month.netCashFlow < 0
                          ? '#c2331d'
                          : month.netCashFlow === 0
                            ? '#9a9791'
                            : '#171514'
                      }
                    />
                    <text
                      x={x(index)}
                      y={month.netCashFlow < 0 ? top + height + 16 : top - 10}
                      textAnchor="middle"
                      fill={month.netCashFlow < 0 ? '#c2331d' : '#171514'}
                      fontSize="10"
                      fontWeight="700"
                    >
                      {manLabel(month.netCashFlow)}
                    </text>
                  </g>
                )
              })
            )}
          </svg>
          <div className="df-month-buttons">
            {months.map((month, index) => (
              <button
                key={month.month}
                type="button"
                aria-label={
                  monthLabel(month.month) +
                  ' 상세 보기' +
                  (month.month === data.summary.lowestNetCashFlowMonth
                    ? ' · 예상 순현금흐름 최저 월'
                    : '')
                }
                aria-pressed={selected?.month === month.month}
                style={{ left: x(index) / 10 + '%' }}
                onClick={() => select(month.month)}
              >
                {Number(month.month.slice(5))}월
                {month.month === data.summary.lowestNetCashFlowMonth && (
                  <span className="df-lowest-dot" title="예상 순현금흐름 최저 월">
                    ·
                  </span>
                )}
              </button>
            ))}
          </div>
        </div>
      </div>
      <div className="df-chart-legend">
        {view === 'compare' && (
          <span>
            <i className="df-legend-actual" />
            지난 1년 실적
          </span>
        )}
        <span>
          <i className="df-legend-forecast" />
          {forecastLabel}
        </span>
      </div>
      <p className="df-chart-period">
        실제 {months[0]!.actualMonth} ~ {months[11]!.actualMonth} · 예상 {months[0]!.month} ~{' '}
        {months[11]!.month}
      </p>
      {selected && (
        <section className="df-month-detail" aria-label="선택 월 상세" aria-live="polite">
          <div>
            <h3>{monthLabel(selected.month)}</h3>
            <span>예상 순현금흐름</span>
            <strong className={selected.netCashFlow < 0 ? 'df-negative' : ''}>
              {formatWonDelta(selected.netCashFlow)}
            </strong>
          </div>
          <div>
            <span>예상 유입</span>
            <strong>{formatWon(selected.inflow)}</strong>
          </div>
          <div>
            <span>예상 유출</span>
            <strong>{formatWon(selected.outflow)}</strong>
          </div>
          <div>
            <span>{monthLabel(selected.actualMonth)} 실제</span>
            <strong>
              {selected.actual === null ? '자료 없음' : formatWonDelta(selected.actual)}
            </strong>
          </div>
        </section>
      )}
      <details className="df-data-table">
        <summary>월별 수치를 표로 보기</summary>
        <div>
          <table>
            <caption>실적과 적용 결과 · 원 단위</caption>
            <thead>
              <tr>
                <th>예상 월</th>
                <th>비교 실적 월</th>
                <th>실제 순현금흐름</th>
                <th>예상 순현금흐름</th>
                <th>예상 월말 잔액</th>
              </tr>
            </thead>
            <tbody>
              {months.map((month) => (
                <tr key={month.month}>
                  <th>{month.month}</th>
                  <td>{month.actualMonth}</td>
                  <td>{month.actual === null ? '자료 없음' : formatWonDelta(month.actual)}</td>
                  <td>{formatWonDelta(month.netCashFlow)}</td>
                  <td>{formatWon(month.endingBalance)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </section>
  )
}
