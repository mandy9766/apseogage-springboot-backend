import { useQuery } from '@tanstack/react-query'
import { useReadScope } from '@/features/diagnostic-summary/scope'
import { formatWon } from '@/shared/lib/money'
import { SimulationButton } from '@/features/twin/TwinReport'
import { CashFlowChart } from './CashFlowChart'
import { monthLabel, type CashFlowChartData } from './model'
import { loadActivePlan, type ActivePlanData } from './active-plan-api'
import styles from '@/features/twin/twin.module.css'
import './dashboard.css'
import { SimulationGuide } from '@/features/simulation-guide/SimulationGuide'
import { readableLimitations } from '@/features/result-comparison/limitations'

type Props = {
  onCreate?: () => void
  onHistory?: () => void
  canCreate?: boolean
  onGuideStart?: () => void
}

export function ActivePlanDashboard({
  onCreate,
  onHistory,
  onGuideStart,
  canCreate = false,
}: Props) {
  const context = useReadScope()
  const query = useQuery({
    queryKey: ['active-plan-dashboard', ...context.key],
    enabled: !!context.scope,
    queryFn: ({ signal }) => loadActivePlan(context.scope!, signal),
    retry: false,
  })
  // Failed revalidation can be permission loss; never retain the previous result in that state.
  const data = context.scope && !query.isError ? query.data : undefined
  const reason =
    context.reason ??
    (query.isError
      ? '현재 적용 계획을 불러오지 못했어요.'
      : query.isPending
        ? '현재 적용 계획을 불러오고 있어요.'
        : data === null
          ? '현재 적용한 계획이 없어요.'
          : null)
  const retry =
    context.retryScope ??
    (query.isError
      ? () => {
          void query.refetch()
        }
      : undefined)
  return (
    <div className={styles.report}>
      {data === null && !context.reason && !query.isError && !query.isPending ? (
        <section aria-label="시뮬레이션 시작 안내">
          <SimulationGuide
            onStart={canCreate ? (onGuideStart ?? onCreate) : undefined}
            startLabel="시뮬레이션 시작하기"
          />
        </section>
      ) : reason ? (
        <>
          <h1 className={styles.heading}>현재 적용 계획</h1>
          <div className={styles.note} role={retry ? 'alert' : 'status'}>
            {reason}
          </div>
          {retry && (
            <button className={styles.retry} onClick={retry}>
              다시 불러오기
            </button>
          )}
          <div style={{ display: 'flex', gap: 8 }}>
            <button className={styles.button} disabled={!onHistory} onClick={onHistory}>
              저장 계획 보기
            </button>
            <SimulationButton ready={canCreate} onClick={onCreate} label="다른 계획 만들기" />
          </div>
        </>
      ) : data ? (
        <ActivePlanContent
          key={`${JSON.stringify(context.key)}:${data.report.resultId}`}
          data={data}
          onCreate={onCreate}
          onHistory={onHistory}
          canCreate={canCreate}
        />
      ) : null}
    </div>
  )
}

function ActivePlanContent({
  data: { plan, report },
  onCreate,
  onHistory,
  canCreate,
}: Props & { data: ActivePlanData }) {
  const rows = report.scenarioMonthly
  const chart: CashFlowChartData = {
    result: {
      id: report.resultId,
      version: String(report.basis.scenarioVersion),
      type: 'ACTIVE_PLAN',
      label: plan.name,
    },
    historicalMonthly: report.historicalActualMonthly.flatMap((row) =>
      row.netCashFlow == null ? [] : [{ month: row.month, netCashFlow: row.netCashFlow }],
    ),
    forecastMonthly: rows.map((row) => ({ ...row, inflow: row.cashIn, outflow: row.cashOut })),
    summary: {
      lowestNetCashFlowMonth: rows.reduce((lowest, row) =>
        row.netCashFlow < lowest.netCashFlow ? row : lowest,
      ).month,
    },
  }
  const events = plan.cardTimeline
    .flatMap((card) =>
      card.executionMonths.flatMap((month) => {
        const row = rows.find((row) => row.month === month)
        return row ? [{ ...card, month, balance: row.endingBalance }] : []
      }),
    )
    .sort((a, b) => a.month.localeCompare(b.month) || a.cardId.localeCompare(b.cardId))
  const outside = plan.cardTimeline.some((card) =>
    card.executionMonths.some((month) => !rows.some((row) => row.month === month)),
  )
  const risk = report.monthlyRisk
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 34 }}>
      <div
        className="prototype-dashboard-columns"
        style={{ display: 'flex', alignItems: 'flex-start', gap: 64 }}
      >
        <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 10 }}>
          <p style={{ color: 'var(--brand)', font: 'var(--fw-bold) 12px/1 var(--font-ui)' }}>
            현재 적용 계획
          </p>
          <h1
            style={{ font: '700 26px/1.5 var(--font-ui)', color: 'var(--text-title)', margin: 0 }}
          >
            {plan.name}
          </h1>
          <p className={styles.note}>
            {risk.firstCashGapMonth
              ? `${monthLabel(risk.firstCashGapMonth)}에 월말 잔액이 부족할 것으로 예상돼요.`
              : '기준월부터 12개월, 예상 월말 잔액이 마이너스인 달은 없어요.'}
          </p>
          <p className={styles.note}>
            가장 적은 월말 잔액은 <strong>{formatWon(risk.minimumMonthEndBalance)}</strong>이에요.
            월중 자금 부족 여부는 별도로 확인해야 해요.
          </p>
          <p className={styles.note}>
            {plan.latestReevaluation ? '최근 완료한 재평가 결과' : '저장 당시 결과'} ·{' '}
            {monthLabel(report.basis.baseMonth)} 기준
          </p>
          {plan.stale && (
            <p role="status" className={styles.note}>
              새 자료가 있어요. 현재 표시는 이전 계산 결과이며, 새 계산이 완료되기 전까지 이전
              기준을 확인해 주세요.
            </p>
          )}
          <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end', paddingTop: 6 }}>
            <button
              className={styles.button}
              disabled={!onHistory}
              onClick={onHistory}
              title="저장 계획 목록에서 상태를 확인해 주세요."
            >
              저장 계획 보기
            </button>
            <SimulationButton ready={!!canCreate} onClick={onCreate} label="다른 계획 만들기" />
          </div>
          <a
            className={styles.moreLink}
            href={`/scenarios/result?resultId=${encodeURIComponent(report.resultId)}`}
          >
            계산 결과 자세히 보기 ›
          </a>
          {report.dataBasis.limitations.length > 0 && (
            <p className={styles.note}>
              {readableLimitations(report.dataBasis.limitations).join(' · ')}
            </p>
          )}
          <div className="df-app df-prototype-insights">
            <CashFlowChart data={chart} />
            <details className="df-details">
              <summary>상세 수치와 데이터 기준</summary>
              <section className="df-kpis" aria-label="핵심 지표">
                {[
                  ['현재 현금', '미제공', '저장된 계산 결과에 현재 계좌 잔액은 포함되지 않아요.'],
                  [
                    '기준월 순현금흐름',
                    formatWon(rows[0]!.netCashFlow),
                    `${monthLabel(report.basis.baseMonth)} · 월 전체 예상`,
                  ],
                  [
                    '기준월 다음 3개월 누적 순현금',
                    formatWon(rows.slice(1, 4).reduce((sum, row) => sum + row.netCashFlow, 0)),
                    '기준월 제외 · 같은 결과의 월별 합계',
                  ],
                  [
                    '예상 최저 월말 잔액',
                    formatWon(risk.minimumMonthEndBalance),
                    `${monthLabel(risk.minimumMonthEndBalanceMonth)} · 월말 계산`,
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
                기준월 예상 유입 {formatWon(rows[0]!.cashIn)} · 예상 유출{' '}
                {formatWon(rows[0]!.cashOut)}
              </p>
              <p>
                일 단위 최저 잔액 {formatWon(report.dailyRisk.minimumBalance)} ·{' '}
                {report.dailyRisk.minimumBalanceAt} · {report.dailyRisk.riskBasis.from} ~{' '}
                {report.dailyRisk.riskBasis.to}
              </p>
              <p>
                결과 ID: {report.resultId} · 계획 버전 {report.basis.scenarioVersion} · Twin 버전{' '}
                {report.basis.twinVersion}
              </p>
              <ul>
                {readableLimitations([
                  ...report.dataBasis.limitations,
                  ...report.dailyRisk.riskBasis.limitations,
                ]).map((text, index) => (
                  <li key={index}>{text}</li>
                ))}
              </ul>
            </details>
          </div>
        </div>
        <aside
          className="prototype-dashboard-schedule"
          aria-label="맞춤 계획 일정"
          style={{
            width: 336,
            flex: '0 0 auto',
            display: 'flex',
            flexDirection: 'column',
            gap: 14,
          }}
        >
          <h2
            style={{
              font: 'var(--fw-bold) 12px/1 var(--font-ui)',
              color: 'var(--brand)',
              margin: 0,
            }}
          >
            맞춤 계획 일정 · {events.length}건
          </h2>
          {outside && (
            <p className={styles.note}>이번 결과의 12개월 범위 밖 실행 월은 목록에서 제외했어요.</p>
          )}
          {events.length === 0 && (
            <p className={styles.note}>이번 예상 기간에 등록된 실행 일정이 없어요.</p>
          )}
          <div style={{ maxHeight: 464, overflowY: 'auto', paddingRight: 6 }}>
            {events.map((event) => (
              <div key={`${event.cardId}:${event.month}`} style={{ display: 'flex', gap: 12 }}>
                <div style={{ width: 10, flex: '0 0 auto', borderLeft: '1px solid var(--line)' }} />
                <div
                  style={{
                    flex: 1,
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 5,
                    paddingBottom: 20,
                  }}
                >
                  <span className={styles.note}>{monthLabel(event.month)}</span>
                  <strong style={{ color: 'var(--text-title)' }}>{event.title}</strong>
                  <span className={styles.note}>
                    그 달 예상 월말 잔액 {formatWon(event.balance)}
                  </span>
                  {event.completed === true && <span className={styles.note}>실행 완료</span>}
                </div>
              </div>
            ))}
          </div>
        </aside>
      </div>
    </div>
  )
}
