import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { eokManwon, manwon, money, monthLabel, type Baseline } from './model'
import { useTwin } from './useTwin'
import { TwinNotice, TwinSection, TwinMoreLink } from './TwinReport'
import type { MonthCursor } from './monthSelection'
import styles from './twin.module.css'
import { MonthlyCashChart } from './MonthlyCashChart'
import { averageDifference, loadMonthCashflow } from './cashflowData'
import { ObservedCashChart } from './ObservedCashChart'
import { DiagnosticCostChart } from './DiagnosticCostChart'
import { ScheduledCards } from './ScheduledCards'
import { MonthTransactionCards } from './MonthTransactionCards'
import { TwinAssumptionsDialog } from './TwinAssumptionsDialog'

/* 요약 리포트·돈 흐름 위 문장 (Spec 2026-09-28-demo-summary-and-anomaly-chart 1·2).
   예전에는 AI 요약이었는데 LLM 이 늦거나(20초 타임아웃) 검증에 떨어지면 빈칸이 됐다. 문장 모양을 사장님이
   정해 준 뒤로는 Twin 숫자로 여기서 바로 쓴다 — 늘 같은 문장이고 기다리지 않는다. */
const headline = { font: '700 17px/1.5 var(--font-ui)', color: 'var(--text-title)', margin: 0 } as const
const bodyLine = {
  margin: 0,
  font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)',
  color: 'var(--text-muted)',
} as const

function yearSentence(net: number | null, average: number | null | undefined) {
  if (net == null || average == null) return null
  return `최근 1년 동안 순현금흐름은 ${manwon(net)}으로, 월평균 ${manwon(Math.abs(average))}이 ${average < 0 ? '모자랐어요' : '남았어요'}.`
}

function monthSentences(
  month: string,
  net: number | null | undefined,
  average: number | null | undefined,
) {
  const difference = averageDifference(net, average)
  return [
    net == null ? null : `${monthLabel(month)} 순현금흐름은 ${manwon(net)}이에요.`,
    difference == null
      ? null
      : difference === 0
        ? '순현금흐름이 최근 1년 월평균과 같아요.'
        : `순현금흐름이 최근 1년 월평균보다 ${manwon(Math.abs(difference))} ${difference > 0 ? '더' : '덜'} 남았어요.`,
  ].filter((line): line is string => line != null)
}

function DiagnosticReadState({ state }: { state: ReturnType<typeof useTwin> }) {
  if (state.error)
    return (
      <button className={styles.retry} onClick={state.refresh}>
        분석 다시 확인
      </button>
    )
  return <TwinNotice state={state} />
}

const FORECAST_WIDTH = 1180
const FORECAST_HEIGHT = 176
/* 최저점 라벨이 잘리지 않도록 svg 위에 비워 두는 높이(px). 관측 그래프(ObservedCashChart)와 같다. */
const FORECAST_LABEL_ROOM = 26

/* 프로토타입의 "앞으로 30일, 통장에 남는 돈" 그래프. 최저점 위 빨간 라벨과 아래 날짜 눈금(9.25 · 10.5 …)만
   두고, 기간·최저 잔액 문장과 일별 상세 표는 뺐다 (S15P21A308-492). 일별 수치는 여전히 점의 title 로 볼 수 있다. */
function DailyForecast({ baseline }: { baseline: Baseline }) {
  const rows = baseline.daily!
  const reserve = baseline.minimumReserveAmount
  const values = rows.map((r) => r.endingBalance)
  const low = Math.min(...values, reserve ?? Infinity)
  const high = Math.max(...values, reserve ?? -Infinity)
  const padding = Math.max(1, (high - low) * 0.1)
  const y = (value: number) =>
    FORECAST_HEIGHT - ((value - low + padding) / (high - low + 2 * padding)) * FORECAST_HEIGHT
  const x = (index: number) => 6 + index * ((FORECAST_WIDTH - 12) / Math.max(1, rows.length - 1))
  const points = rows.map((r, i) => `${x(i)},${y(r.endingBalance)}`).join(' ')
  const lowest = rows.reduce((a, b) => (b.endingBalance < a.endingBalance ? b : a))
  const lowestIndex = rows.indexOf(lowest)
  const shortDay = (date: string) => `${Number(date.slice(5, 7))}.${Number(date.slice(8, 10))}`
  const dayLabel = (date: string) => `${Number(date.slice(5, 7))}월 ${Number(date.slice(8, 10))}일`
  // 프로토타입의 8.1 · 8.10 · 8.20 · 8.30 처럼 처음·⅓·⅔·끝 네 날짜를 눈금으로 둔다.
  const ticks = [...new Set([0, 1, 2, 3].map((k) => Math.round(((rows.length - 1) * k) / 3)))]
  return (
    <div className={styles.forecast}>
      <div className={styles.chartLegend}>
        <span>
          <i />
          예상 잔액
        </span>
        {reserve != null && (
          <span>
            <i className={styles.reserveSwatch} />
            지키고 싶은 {manwon(reserve)}
          </span>
        )}
      </div>
      <div className={styles.chartCanvas} style={{ paddingTop: FORECAST_LABEL_ROOM }}>
        <svg
          viewBox={`0 0 ${FORECAST_WIDTH} ${FORECAST_HEIGHT}`}
          width="100%"
          height={FORECAST_HEIGHT}
          preserveAspectRatio="none"
          role="img"
          aria-label="향후 30일 예상 잔액과 최소 유지 잔액"
          style={{ overflow: 'visible' }}
        >
          {reserve != null && (
            <rect
              x="0"
              y={y(reserve)}
              width={FORECAST_WIDTH}
              height={Math.max(0, FORECAST_HEIGHT - y(reserve))}
              fill="#FDF1F0"
            />
          )}
          {/* 기준선은 프로토타입처럼 면 아래에 둔다. 잔액이 기준선 위에 있는 동안은 면에 가려 양 끝만
              살짝 보이고, 기준선 아래로 내려간 구간에서만 선이 드러난다. */}
          {reserve != null && (
            <line
              x1="0"
              x2={FORECAST_WIDTH}
              y1={y(reserve)}
              y2={y(reserve)}
              stroke="#D92D20"
              strokeDasharray="5 4"
            />
          )}
          <polygon
            points={`6,${FORECAST_HEIGHT} ${points} ${FORECAST_WIDTH - 6},${FORECAST_HEIGHT}`}
            fill="var(--ivory-100)"
          />
          <polyline points={points} fill="none" stroke="var(--ink-900)" strokeWidth="2" />
          {rows.map((row, i) => (
            <circle
              key={row.date}
              cx={x(i)}
              cy={y(row.endingBalance)}
              r={i === lowestIndex ? 5 : 2.4}
              fill={i === lowestIndex ? 'var(--brand)' : 'var(--ink-900)'}
              stroke={i === lowestIndex ? 'var(--white)' : 'none'}
              strokeWidth="1.6"
            >
              <title>
                {row.date}: {money(row.endingBalance)}
              </title>
            </circle>
          ))}
        </svg>
        <span
          className={styles.lowestLabel}
          data-testid="forecast-lowest-label"
          style={{
            left: `clamp(64px, ${((x(lowestIndex) / FORECAST_WIDTH) * 100).toFixed(2)}%, calc(100% - 64px))`,
            top: FORECAST_LABEL_ROOM + y(lowest.endingBalance) - 10,
          }}
        >
          <span>
            <small>가장 적게 남는 날</small>
            <b>
              {dayLabel(lowest.date)} · {manwon(lowest.endingBalance)}
            </b>
          </span>
          <i aria-hidden="true" />
        </span>
      </div>
      <div className={styles.axisTicks} aria-hidden="true">
        {ticks.map((index) => (
          <span key={index}>{shortDay(rows[index]!.date)}</span>
        ))}
      </div>
    </div>
  )
}

/** [라벨, 값(숫자면 원 단위로 표기), 부제(없으면 생략), 색(없으면 위치 기본값)] */
type CashRowItem = [string, number | string | null | undefined, string?, string?]
function CashRow({ rows }: { rows: CashRowItem[] }) {
  return (
    <div className={styles.cashRow}>
      {rows.map(([label, value, note, color], i) => (
        <div key={label} className={styles.metric}>
          <span className={styles.note}>{label}</span>
          <strong
            style={{
              color:
                color ??
                (i === 0 ? 'var(--money-in)' : i === 1 ? 'var(--money-out)' : 'var(--text-title)'),
            }}
          >
            {typeof value === 'string' ? value : money(value)}
          </strong>
          {note && <span className={styles.note}>{note}</span>}
        </div>
      ))}
    </div>
  )
}
export function TwinDiagnosticSummary({ onFlow }: { onFlow: (month?: string) => void }) {
  const state = useTwin()
  const { twin } = state.data ?? {}
  const d = twin?.diagnostic
  const months = d?.analyzedMonths ?? []
  const total = (key: 'cashIn' | 'cashOut' | 'netCashFlow') =>
    months.length && months.every((month) => month[key] != null)
      ? months.reduce((sum, month) => sum + month[key]!, 0)
      : null
  if (!state.data || state.error) return <DiagnosticReadState state={state} />
  const sentence = yearSentence(total('netCashFlow'), d?.monthlyAverageNetCashFlow)
  return (
    <>
      <div className={styles.insight}>
        <p className={styles.period}>
          {d?.analysisStart?.slice(0, 10) ?? '기간 확인 전'} ~{' '}
          {d?.analysisEnd?.slice(0, 10) ?? '확인 전'}
        </p>
        <h2>최근 1년 현금흐름 요약</h2>
        {sentence && <p style={headline}>{sentence}</p>}
      </div>
      <TwinSection right={<TwinMoreLink onClick={() => onFlow()}>돈 흐름 보기</TwinMoreLink>}>
        <CashRow
          rows={[
            // 1년 합계는 억 단위가 되므로 억·만원으로 적는다. 정확한 원 단위는 월별 상세에 있다.
            ['들어온 돈', eokManwon(total('cashIn')), '최근 1년 합계'],
            ['나간 돈', eokManwon(total('cashOut')), '최근 1년 합계'],
            ['남은 돈', eokManwon(total('netCashFlow')), '최근 1년 들어온 돈 − 나간 돈'],
            ['확인된 잔액', eokManwon(d?.currentCashBalance), '분석 시점 통장 잔액'],
          ]}
        />
      </TwinSection>
      <TwinSection title="달마다 들어온 돈" right={<span className={styles.note}>단위: 만원</span>}>
        <MonthlyCashChart
          months={months}
          baseMonth={twin?.baseDate?.slice(0, 7)}
          onSelect={onFlow}
        />
      </TwinSection>
    </>
  )
}
export function TwinDiagnosticFlow({
  onDetail,
  initialMonth,
  onMonthChange,
  onPlanned,
}: {
  onDetail?: (cursor: MonthCursor) => void
  initialMonth?: string
  /** 달을 고를 때 알린다. 화면 쪽이 주소에 남겨 월 상세에서 돌아와도 같은 달을 연다 (S15P21A308-492). */
  onMonthChange?: (month: string) => void
  /* 계좌에 아직 없는 확정 지출을 넣는 자리. 앞으로 나갈 돈을 보다가
     빠진 것을 발견하는 흐름이라 이 구획에 둔다 (S15P21A308-485). */
  onPlanned?: () => void
}) {
  const state = useTwin()
  const [selected, setSelected] = useState<string | undefined>(initialMonth)
  const [editing, setEditing] = useState(false)
  const d = state.data?.twin.diagnostic
  const months = d?.analyzedMonths ?? []
  const month = months.find((m) => m.month === selected) ?? months.at(-1)
  const daily = state.data?.baseline.daily
  const costs = useQuery({
    queryKey: [
      'flow-month-cashflow',
      state.scope?.userId,
      state.scope?.businessId,
      state.scope?.storeId,
      state.data?.twin.twinVersion,
      month?.month,
    ],
    queryFn: ({ signal }) =>
      loadMonthCashflow(state.scope!, state.data!.twin.twinVersion!, month!.month!, signal),
    enabled: !!state.scope && !!state.data && !!month?.month,
    retry: false,
  })
  if (!state.data || state.error) return <DiagnosticReadState state={state} />
  if (!month?.month)
    return (
      <p className={styles.note}>
        조회할 월별 거래가 아직 없어요.{' '}
        <a className={styles.retry} href="#connect">
          자료 연결 확인
        </a>
      </p>
    )
  const { twin, baseline } = state.data
  const isCurrent = month?.month === twin.baseDate?.slice(0, 7)
  const difference = averageDifference(month?.netCashFlow, d?.monthlyAverageNetCashFlow)
  const summary = monthSentences(month.month, month.netCashFlow, d?.monthlyAverageNetCashFlow)
  const calculation = baseline.calculation
  const pending = calculation?.status === 'PENDING' || calculation?.status === 'RUNNING'
  const missing = [
    d?.remainingFixedCost == null ? '남은 고정비' : '',
    d?.taxReserve == null ? '세금 준비금' : '',
    d?.currentCashBalance == null ? '계좌 잔액' : '',
  ].filter(Boolean)
  const scheduled = (twin.scheduledCashflows ?? [])
    .filter(
      (row) =>
        row.expectedAt &&
        new Date(row.expectedAt).toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' }) >=
          (twin.baseDate ?? '') &&
        row.reconciliationStatus !== 'MATCHED',
    )
    .sort((a, b) => a.expectedAt!.localeCompare(b.expectedAt!))
  return (
    <>
      <TwinNotice state={state} compact />
      <TwinSection
        title="달마다 오간 돈"
        right={<span className={styles.note}>단위: 만원</span>}
        note="선택한 달에 확인된 계좌 거래를 보여드려요. 전체 가게 거래와는 범위가 다를 수 있어요."
      >
        <div className={styles.months}>
          {months.map((m) => (
            <button
              className={styles.month}
              key={m.month}
              aria-label={`${m.month} 선택`}
              onClick={() => {
                setSelected(m.month)
                if (m.month) onMonthChange?.(m.month)
              }}
              aria-pressed={m === month}
            >
              {m.month ===
                new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' }).slice(0, 7) && (
                <span className={styles.today}>오늘 · {monthLabel(m.month!)}</span>
              )}
              <span>{m.month ? monthLabel(m.month) : '월 확인 전'}</span>
              {m.netCashFlow == null
                ? '확인 전'
                : Math.floor(m.netCashFlow / 10000).toLocaleString('ko-KR')}
            </button>
          ))}
        </div>
      </TwinSection>
      {/* 선택한 달의 순현금흐름과 최근 1년 월평균과의 차이. 잔액 문장은 아래 큰 숫자와 겹쳐 두지 않는다. */}
      {summary.length > 0 && (
        <section aria-label="선택한 달 요약" style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          {summary.map((line, index) => (
            <p key={line} style={index === 0 ? headline : bodyLine}>
              {line}
            </p>
          ))}
        </section>
      )}
      <div className={styles.insight}>
        <p className={styles.note}>
          {isCurrent
            ? d?.availableCash != null
              ? '지금 마음 편히 쓸 수 있는 돈'
              : '현재 확인된 통장 잔액'
            : `${monthLabel(month?.month ?? '')}에 실제로 남은 돈`}
        </p>
        <strong style={{ font: '700 44px/1.1 var(--font-num)' }}>
          {money(isCurrent ? (d?.availableCash ?? d?.currentCashBalance) : month?.netCashFlow)}
        </strong>
        <p className={styles.note}>
          {isCurrent
            ? d?.availableCash != null
              ? `통장 잔액에서 남은 고정비 ${money(d?.remainingFixedCost)}와 세금 준비금 ${money(d?.taxReserve)}을 뺀 금액이에요.`
              : // "지금 마음 편히 쓸 수 있는 돈" = 잔액 − 남은 고정비 − 세금 준비금. 그 셋 중 빠진 것이 있으면
                // 계산할 수 없어 잔액을 그대로 보여 주고, 무엇이 빠져서 그런지와 이 숫자의 뜻을 적는다.
                `${
                  missing.length
                    ? `${missing.join('·')}을 아직 확인하지 않아 "지금 쓸 수 있는 돈" 은 계산하지 못했어요.`
                    : '쓸 수 있는 돈을 계산할 자료가 아직 부족해요.'
                } 위 금액은 남은 고정비와 세금을 빼기 전 통장 잔액이에요.`
            : '선택한 달에 들어온 돈에서 나간 돈을 뺀 금액이에요.'}
        </p>
        {/* 이번 달 큰 숫자(잔액)와 아래 "N월 남은 돈"(순현금흐름)은 다른 지표라 값이 다를 수 있다.
            잔액 − 순현금흐름을 "시작 잔액" 으로 계산해 내보내지 않는다 — 잔액이 잡힌 계좌 범위와 거래가
            관측된 범위가 다를 수 있어 그 차이는 시작 잔액이 아닐 수 있다. 서버가 월초 잔액을 내려 주면
            그때 실제 값으로 안내를 붙인다 (S15P21A308-492 후속). */}
      </div>
      {/* 프로토타입처럼 만원 단위로 적는다. 정확한 원 단위는 위 큰 숫자와 월별 상세에 있다. */}
      <CashRow
        rows={[
          [`${monthLabel(month.month)} 들어온 돈`, manwon(month?.cashIn)],
          [
            `${monthLabel(month.month)} 나간 돈`,
            month?.cashOut == null ? manwon(null) : `-${manwon(month.cashOut)}`,
          ],
          [`${monthLabel(month.month)} 남은 돈`, manwon(month?.netCashFlow)],
          // 기준은 기준월 앞 12개월 중 자료가 온전한 달의 순현금흐름 평균(monthlyAverageNetCashFlow).
          // "작년" 은 달력 연도로 읽혀 어긋나고 "보통 달" 은 기간이 없어 모호해 "최근 1년" 으로 적는다.
          // 많으면 유입 색, 적으면 안내(파랑) 색 — 프로토타입의 "+106만원 많아요 / -20만원 적어요".
          [
            '최근 1년 평균보다',
            difference == null
              ? '비교 기준 확인 필요'
              : difference === 0
                ? '평균과 같아요'
                : `${difference > 0 ? '+' : '-'}${manwon(Math.abs(difference))} ${difference > 0 ? '많아요' : '적어요'}`,
            d?.monthlyAverageNetCashFlow != null
              ? `최근 1년은 한 달에 ${manwon(d.monthlyAverageNetCashFlow)}씩 남았어요.`
              : '최근 1년 자료가 아직 없어 비교할 수 없어요.',
            difference == null || difference === 0
              ? 'var(--text-title)'
              : difference > 0
                ? 'var(--money-in)'
                : 'var(--info-text)',
          ],
        ]}
      />
      {/* 프로토타입처럼 이번 달은 "앞으로 30일" 예상과 나갈 돈·들어올 돈 카드만 두고, 관측 그래프와
          고정비·정산 입금 카드는 지난 달에만 보인다 (S15P21A308-492). */}
      {!isCurrent && (
        <TwinSection
          title={`${monthLabel(month.month)} 상세 거래 내역`}
          note="선택한 달의 실제 거래를 날짜별로 모았어요."
        >
          {costs.isError ? (
            <p role="alert" className={styles.note}>
              거래 흐름을 불러오지 못했어요.{' '}
              <button className={styles.retry} onClick={() => void costs.refetch()}>
                다시 불러오기
              </button>
            </p>
          ) : costs.data ? (
            costs.data.transactionCount > 0 ? (
              <ObservedCashChart key={month.month} month={month.month} rows={costs.data.daily} />
            ) : (
              <p className={styles.note}>선택한 달에 거래가 없어요.</p>
            )
          ) : (
            <p role="status" className={styles.note}>
              선택한 달의 거래 흐름을 불러오고 있어요.
            </p>
          )}
        </TwinSection>
      )}
      {!isCurrent && costs.data && (
        <MonthTransactionCards month={month.month} items={costs.data.items} />
      )}
      {isCurrent && (
        <TwinSection
          title="앞으로 30일, 통장에 남는 돈"
          right={<TwinMoreLink onClick={onPlanned}>＋ 해당 월 예정 추가</TwinMoreLink>}
          note={
            // 프로토타입 문구의 앞 문장만 쓴다. 뒤의 "N월 D일에 가장 적게 남아요" 는 그래프 위 빨간 라벨과 겹친다.
            daily
              ? '지금까지의 흐름대로 흘러가면 이렇게 돼요.'
              : pending
                ? '확인한 조건으로 예상 잔액을 계산하고 있어요.'
                : '운영비와 입금 조건을 확인하면 30일 흐름을 볼 수 있어요.'
          }
        >
          {daily ? (
            <DailyForecast baseline={state.data!.baseline} />
          ) : (
            <div className={styles.flowPreparation}>
              <strong>
                {pending
                  ? '예상 잔액 계산 중'
                  : calculation?.status === 'FAILED'
                    ? '계산을 다시 확인해 주세요'
                    : '예상에 필요한 조건을 확인해 주세요'}
              </strong>
              <p className={styles.note}>
                {pending
                  ? '계산이 끝나면 이 자리에 그래프가 표시돼요.'
                  : '저장된 조건을 불러와 빠진 항목만 확인할 수 있어요.'}
              </p>
              {pending ? (
                <button className={styles.retry} onClick={state.refresh}>
                  계산 상태 확인
                </button>
              ) : calculation?.status === 'FAILED' && calculation.retryable ? (
                <button
                  className={styles.button}
                  disabled={state.retrying}
                  onClick={() => void state.retryCalculation()}
                >
                  계산 다시 시도
                </button>
              ) : (
                <button className={styles.button} onClick={() => setEditing(true)}>
                  예상 준비하기
                </button>
              )}
              {state.retryError && <p role="alert">{state.retryError}</p>}
            </div>
          )}
        </TwinSection>
      )}
      {isCurrent && (
        <ScheduledCards
          rows={scheduled}
          recurringOutflows={twin.recurringOutflows}
          upcomingEstimated={twin.upcomingEstimatedCashflows}
          assumptions={twin.assumptions}
          baseDate={twin.baseDate ?? ''}
        />
      )}
      <TwinSection
        title={isCurrent ? '무엇에 쓰나요' : `${monthLabel(month?.month ?? '')}에 무엇에 썼나요`}
        note="선택한 달의 지출을 분류별로 모았어요."
        right={
          <TwinMoreLink
            onClick={
              state.scope && state.data && month?.month && onDetail
                ? () =>
                    onDetail({
                      scope: state.scope!,
                      version: state.data!.twin.twinVersion!,
                      month: month.month!,
                    })
                : undefined
            }
          >
            자세히 확인하기
          </TwinMoreLink>
        }
      >
        {costs.isError ? (
          <p role="alert" className={styles.note}>
            지출 구성을 불러오지 못했어요.{' '}
            <button className={styles.retry} onClick={() => void costs.refetch()}>
              다시 불러오기
            </button>
          </p>
        ) : costs.data ? (
          <DiagnosticCostChart
            label={`${month?.month} 지출 구성`}
            emptyLabel="선택한 달에 지출이 없어요."
            diagnostic={{
              monthlyAverageCashOut: costs.data.total,
              monthlyAverageCashOutByCategory: costs.data.rows,
            }}
          />
        ) : (
          <p role="status" className={styles.note}>
            선택한 달의 지출을 모으고 있어요.
          </p>
        )}
      </TwinSection>
      {editing && state.scope && (
        <TwinAssumptionsDialog
          key={`${state.scope.storeId}:${twin.twinVersion}`}
          scope={state.scope}
          twin={twin}
          baseline={baseline}
          onClose={() => setEditing(false)}
          onSaved={(version) => {
            setEditing(false)
            state.selectVersion(version)
          }}
        />
      )}
    </>
  )
}
