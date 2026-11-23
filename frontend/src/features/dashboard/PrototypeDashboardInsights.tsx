import { formatWon, formatWonDelta } from '@/shared/lib/money'
import { CashFlowChart } from './CashFlowChart'
import { monthAt, monthLabel } from './model'
import { demoDashboard } from './sample'
import './dashboard.css'

/**
 * v7 대시보드의 기존 레이아웃 안에 FE-008에서 추가된 분석 기능만 끼워 넣는다.
 * 상단 결론, 액션, 맞춤 일정 등 원본 대시보드 요소는 이 컴포넌트가 소유하지 않는다.
 */
export function PrototypeDashboardInsights() {
  const data = demoDashboard
  const first = data.forecastMonthly[0]!
  const resultLabel = data.result.label
  const monthlyRisk = data.summary.riskResolution === 'MONTHLY'

  return (
    <div className="df-app df-prototype-insights">
      <CashFlowChart data={data} />
      <details className="df-details">
        <summary>상세 수치와 데이터 기준</summary>
        <section className="df-kpis" aria-label="핵심 지표">
          {[
            ['현재 현금', formatWon(data.currentCashBalance), '현금성 계좌 잔액 · 실제'],
            [
              '이번 달 순현금흐름',
              formatWonDelta(data.summary.thisMonthNetCashFlow),
              `${monthLabel(data.baseMonth)} · 월 전체 예상`,
            ],
            [
              '향후 3개월 누적 순현금',
              formatWonDelta(data.summary.nextThreeMonthsNetCashFlow),
              `${monthAt(data.baseMonth, 1)} ~ ${monthAt(data.baseMonth, 3)} · 이번 달 제외`,
            ],
            [
              monthlyRisk ? '예상 최저 월말 잔액' : '예상 최저 잔액',
              formatWon(data.summary.minimumBalance),
              `${data.summary.minimumBalanceAt} · ${monthlyRisk ? '월말' : '일 단위'} 계산`,
            ],
          ].map(([label, amount, note]) => (
            <article key={label}>
              <h2>{label}</h2>
              <strong>{amount}</strong>
              <p>{note}</p>
            </article>
          ))}
        </section>
        <p>
          이번 달 예상 유입 {formatWon(first.inflow)} · 예상 유출 {formatWon(first.outflow)}
        </p>
        <p>
          기준 {data.asOf.replace('T', ' ').slice(0, 16)} · {resultLabel} · {data.result.version}
        </p>
        <p>
          결과 ID: {data.result.id} · 기준월: {data.baseMonth}
        </p>
        <ul>
          {data.summary.limitations.map((text) => (
            <li key={text}>{text}</li>
          ))}
        </ul>
      </details>
    </div>
  )
}
