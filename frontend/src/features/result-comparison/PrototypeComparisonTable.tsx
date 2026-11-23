import { formatWon, formatWonDelta } from '@/shared/lib/money'
import { monthLabel } from '../dashboard/model'
import { comparisonMonths } from './model'
import type { ComparisonSnapshot } from './model'
import '../dashboard/dashboard.css'
import './comparison.css'

interface PrototypeComparisonTableProps {
  data: ComparisonSnapshot
  selectedMonthIndex: number
  onSelectMonth: (index: number) => void
}

/** FE-009의 펼친 월별 비교 표만 v7 SimReport 안에서 사용한다. */
export function PrototypeComparisonTable({
  data,
  selectedMonthIndex,
  onSelectMonth,
}: PrototypeComparisonTableProps) {
  const months = comparisonMonths(data)
  const lowMonth = data.plan.summary.minimumBalanceAt.slice(0, 7)

  return (
    <div className="df-app rc-prototype-table">
      <div
        className="rc-table-scroll"
        id="comparison-table"
        tabIndex={0}
        role="region"
        aria-label="월별 숫자 표 스크롤"
      >
        <span id="comparison-low-month-note" hidden>
          최저 잔액이 발생하는 달이에요. 순현금흐름이 가장 낮은 달과는 달라요.
        </span>
        <table aria-labelledby="comparison-table-title" aria-describedby="comparison-table-help">
          <caption>
            <span id="comparison-table-title">월별 순현금흐름 비교 · 단위 원</span>
            <span id="comparison-table-help">행을 누르면 해당 월을 자세히 볼 수 있어요.</span>
          </caption>
          <colgroup>
            <col className="rc-table-month-col" />
            <col />
            <col className="rc-table-money-col" span={4} />
          </colgroup>
          <thead>
            <tr>
              <th scope="col">월</th>
              <th scope="col">이 달에 실행하는 카드</th>
              <th scope="col" className="rc-table-plan-heading">
                현재 계획<small>계획대로 할 때 · 예측</small>
              </th>
              <th scope="col">
                계획을 안 할 때<small>새 계획 없이 운영할 때 · 예측</small>
              </th>
              <th scope="col">
                계획으로 달라지는 돈<small>실행할 때 − 안 할 때</small>
              </th>
              <th scope="col">
                작년 같은 달<small>전년도 실제 기록</small>
              </th>
            </tr>
          </thead>
          <tbody>
            {months.map((month, index) => {
              const delta = month.delta
              const cards = data.report?.schedule.filter((item) => item.month === month.month)

              return (
                <tr
                  key={month.month}
                  className={month.month === lowMonth ? 'rc-table-low-month' : undefined}
                  aria-current={index === selectedMonthIndex ? 'true' : undefined}
                  onClick={() => onSelectMonth(index)}
                >
                  <th scope="row">
                    <button
                      type="button"
                      aria-label={`${monthLabel(month.month)} 선택`}
                      aria-pressed={index === selectedMonthIndex}
                      aria-describedby={
                        month.month === lowMonth ? 'comparison-low-month-note' : undefined
                      }
                      onClick={() => onSelectMonth(index)}
                    >
                      <strong>{Number(month.month.slice(5))}월</strong>
                      <small>{month.month.slice(0, 4)}</small>
                    </button>
                  </th>
                  <td className="rc-table-cards">
                    <div>
                      {cards?.length ? (
                        cards.map((item, cardIndex) => (
                          <span className="rc-table-card" key={`${item.label}-${cardIndex}`}>
                            {item.label}
                          </span>
                        ))
                      ) : (
                        <span className="rc-table-empty">
                          {data.report ? '실행 카드 없음' : '일정 정보 미제공'}
                        </span>
                      )}
                    </div>
                  </td>
                  <td className="rc-table-plan-value">{formatWon(month.plan.netCashFlow)}</td>
                  <td className="rc-table-secondary">{formatWon(month.baseline.netCashFlow)}</td>
                  <td
                    className={`rc-table-delta ${
                      delta < 0 ? 'df-negative' : delta > 0 ? 'df-positive' : ''
                    }`}
                  >
                    {formatWonDelta(delta)}
                  </td>
                  <td className="rc-table-secondary">
                    {month.actual === null ? '자료 없음' : formatWon(month.actual)}
                    <small>{month.actualMonth.replace('-', '.')} · 실제</small>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
    </div>
  )
}
