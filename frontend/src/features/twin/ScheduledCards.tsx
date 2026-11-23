import type { ApprovedAssumptions } from './assumptions'
import { money } from './model'
import {
  byDate,
  daysBetween,
  daysLeftLabel,
  estimatedRows,
  recurringRows,
  replacedPatternIds,
  scheduledRow,
  shortDate,
  type CardRow,
  type Recurring,
  type Scheduled,
  type UpcomingEstimated,
} from './scheduledView'
import styles from './twin.module.css'

/** 앞으로 30일 나갈 돈 · 들어올 돈 카드 두 장. 행 규칙은 scheduledView.ts 주석 참고. */
export function ScheduledCards({
  rows,
  recurringOutflows,
  upcomingEstimated,
  assumptions,
  baseDate,
}: {
  rows: Scheduled[]
  /** 분석이 잡은 반복 지출. 다음 발생일이 있는 것만 나갈 돈에 예상 행으로 올린다 (S15P21A308-492). */
  recurringOutflows?: Recurring[] | null
  /** 엔진 기본 예상이 아는 30일 예정 항목. "예상" 표시로 올린다 (S15P21A308-493). */
  upcomingEstimated?: UpcomingEstimated[] | null
  /** 가정 확인에서 반복 패턴을 대체한 지급이 있으면 그 패턴은 숨긴다. */
  assumptions?: ApprovedAssumptions | null
  baseDate: string
}) {
  const scheduled = rows.map(scheduledRow)
  const estimated = estimatedRows(upcomingEstimated, scheduled)
  const outgoing = [
    ...scheduled.filter((row) => row.direction === 'OUT'),
    ...recurringRows(recurringOutflows, replacedPatternIds(assumptions)),
    ...estimated.filter((row) => row.direction === 'OUT'),
  ].sort(byDate)
  const incoming = [...scheduled, ...estimated]
    .filter((row) => row.direction === 'IN')
    .sort(byDate)
  return (
    <div className={styles.scheduleCards}>
      <ScheduledCard
        title="앞으로 30일 나갈 돈"
        direction="OUT"
        rows={outgoing}
        baseDate={baseDate}
      />
      <ScheduledCard
        title="앞으로 30일 들어올 돈"
        direction="IN"
        rows={incoming}
        baseDate={baseDate}
      />
    </div>
  )
}

function ScheduledCard({
  title,
  direction,
  rows,
  baseDate,
}: {
  title: string
  direction: 'IN' | 'OUT'
  rows: CardRow[]
  baseDate: string
}) {
  const sum = rows.reduce((acc, row) => acc + (row.amount ?? 0), 0)
  const recurringCount = rows.filter((row) => row.recurring).length
  const sign = direction === 'OUT' ? '-' : '+'
  const signed = (amount: number) => `${sign}${money(amount)}`
  return (
    <section className={styles.scheduleCard} aria-label={title}>
      <div className={styles.scheduleHead}>
        <h3>{title}</h3>
        {rows.length > 0 && (
          <span className={styles.scheduleSum}>
            <strong className={direction === 'OUT' ? styles.moneyOut : styles.moneyIn}>
              {signed(sum)}
            </strong>
            {recurringCount > 0 && <small>반복 예상 {recurringCount}건 포함</small>}
          </span>
        )}
      </div>
      {rows.length ? (
        <ul className={styles.scheduleRows}>
          {rows.map((row) => (
            <li key={row.key} className={row.recurring ? styles.recurringRow : undefined}>
              <span className={styles.scheduleWhen}>
                <b>{row.date ? shortDate(row.date) : '날짜 확인 전'}</b>
                {row.date && <small>{daysLeftLabel(daysBetween(baseDate, row.date))}</small>}
              </span>
              <span className={styles.scheduleWhat}>
                <span>
                  {row.name}
                  {row.estimated && <em className={styles.estimatedTag}>예상</em>}
                </span>
                {row.subtitle && <small>{row.subtitle}</small>}
              </span>
              <strong className={direction === 'OUT' ? undefined : styles.moneyIn}>
                {row.amount == null ? money(row.amount) : signed(row.amount)}
              </strong>
            </li>
          ))}
        </ul>
      ) : (
        <p className={styles.note}>
          현재 등록된 {direction === 'OUT' ? '지급' : '입금'} 예정이 없어요.
        </p>
      )}
    </section>
  )
}
