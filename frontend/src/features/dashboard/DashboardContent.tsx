import { useState } from 'react'
import { Link } from 'react-router-dom'
import { formatWon, formatWonDelta } from '@/shared/lib/money'
import { formatManWon } from './format'
import { CashFlowChart } from './CashFlowChart'
import { monthAt, monthLabel } from './model'
import type { DashboardSnapshot } from './model'

export function DashboardContent({ data }: { data: DashboardSnapshot }) {
  const [selectedMonth, setSelectedMonth] = useState<string | null>(null)
  const baseline = data.result.type === 'BASELINE'
  const monthlyRisk = data.summary.riskResolution === 'MONTHLY'
  const resultLabel = baseline ? '기본 예상' : data.result.label
  const first = data.forecastMonthly[0]!
  const schedule = data.planSchedule?.slice().sort((a, b) => a.month.localeCompare(b.month))
  const headline = monthlyRisk
    ? '앞으로 1년, 월말에 남을 돈을 살펴보세요.'
    : data.summary.firstCashGapAt
      ? `${data.summary.firstCashGapAt}에 돈이 모자랄 것으로 예상돼요.`
      : '앞으로 1년, 돈이 모자라는 달 없이 버틸 수 있어요.'

  return (
    <>
      <div className="df-content-grid">
        <div className="df-primary-column">
          <section className="df-conclusion" aria-label="적용 결과 요약">
            <div className="df-result-tag">
              <span className="df-dot" aria-hidden="true" />
              {baseline ? (
                <span>기본 예상 · 현재 흐름을 바탕으로</span>
              ) : (
                <span>
                  <span>{resultLabel}</span> 계획을 적용했을 때
                </span>
              )}
              {data.isSample && <span className="df-sample-tag">샘플 데이터</span>}
            </div>
            <h1>{headline}</h1>
            <p>
              {monthlyRisk ? (
                '월말 잔액 기준이에요. 월중 자금 부족 여부는 별도 확인이 필요해요.'
              ) : (
                <>
                  가장 적게 남는 날의 예상 잔액은{' '}
                  <strong>{formatManWon(data.summary.minimumBalance)}</strong>이에요.
                </>
              )}
              <br />
              예상은 확정된 결과가 아니며, 새 거래와 계획에 따라 달라질 수 있어요.
            </p>
            {!baseline && (
              <div className="df-actions">
                <Link className="df-button" to="/scenarios/editor">
                  계획 수정하기
                </Link>
                <Link className="df-button df-primary" to="/scenarios/editor">
                  다른 계획 만들기 <span aria-hidden="true">›</span>
                </Link>
              </div>
            )}
          </section>
          <CashFlowChart
            data={data}
            selectedMonth={selectedMonth}
            onSelectMonth={setSelectedMonth}
          />
          {baseline && (
            <div className="df-baseline-action">
              <p>채용·장비 구입 같은 계획을 넣으면 1년이 어떻게 달라지는지 미리 볼 수 있어요.</p>
              <Link className="df-button df-primary" to="/scenarios/editor">
                계획 만들어보기 <span aria-hidden="true">›</span>
              </Link>
            </div>
          )}
        </div>
        {baseline ? (
          <aside className="df-baseline-summary" aria-label="기본 예상 요약">
            <span>{monthlyRisk ? '가장 적은 월말 잔액' : '가장 적은 잔액'}</span>
            <strong className={data.summary.minimumBalance < 0 ? 'df-negative' : ''}>
              {formatWon(data.summary.minimumBalance)}
            </strong>
            <span>첫 자금 부족 예상</span>
            <strong>
              {monthlyRisk ? '월중 확인 필요' : (data.summary.firstCashGapAt ?? '예상 없음')}
            </strong>
          </aside>
        ) : (
          <section className="df-schedule" aria-labelledby="schedule-title">
            <div className="df-schedule-heading">
              <span className="df-dot" aria-hidden="true" />
              <h2 id="schedule-title">맞춤 계획 일정</h2>
              <span className="df-rule" />
              {schedule && <small>{schedule.length}건</small>}
            </div>
            {!schedule ? (
              <p className="df-schedule-empty">계획 일정 정보가 아직 연결되지 않았어요.</p>
            ) : !schedule.length ? (
              <p className="df-schedule-empty">예정된 계획 일정이 없어요.</p>
            ) : (
              <ol className="df-schedule-list">
                {schedule.map((event, index) => {
                  const month = data.forecastMonthly.find((item) => item.month === event.month)!
                  return (
                    <li key={event.id} className={index === 0 ? 'df-next-event' : ''}>
                      <span className="df-event-track" aria-hidden="true">
                        <i />
                        <span />
                      </span>
                      <button
                        type="button"
                        className="df-event"
                        aria-pressed={selectedMonth === event.month}
                        onClick={() => setSelectedMonth(event.month)}
                      >
                        <span className="df-event-month">
                          {monthLabel(event.month)}
                          {index === 0 && <b>다음 일정</b>}
                        </span>
                        <span className="df-event-title">
                          <b>{event.title}</b>
                          <strong
                            className={
                              event.cashDelta < 0
                                ? 'df-negative'
                                : event.cashDelta > 0
                                  ? 'df-positive'
                                  : ''
                            }
                          >
                            {formatManWon(event.cashDelta, true)}
                          </strong>
                        </span>
                        <small>그 달 예상 월말 잔액 {formatManWon(month.endingBalance)}</small>
                      </button>
                    </li>
                  )
                })}
              </ol>
            )}
          </section>
        )}
      </div>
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
    </>
  )
}
