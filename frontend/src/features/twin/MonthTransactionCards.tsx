import type { ObservedTransaction } from './cashflowData'
import { money, monthLabel } from './model'
import {
  CARD_ROW_LIMIT,
  FIXED_COST_CATEGORIES,
  SETTLEMENT_CATEGORIES,
  cardCategoryLabel,
  pickCardRows,
} from './monthTransactionRows'
import { shortDate } from './scheduledView'
import styles from './twin.module.css'

export function MonthTransactionCards({
  month,
  items,
}: {
  month: string
  items: ObservedTransaction[]
}) {
  const label = monthLabel(month)
  return (
    <div className={styles.scheduleCards}>
      <TransactionCard
        title={`${label} 고정비`}
        direction="OUT"
        countLabel="큰 지출"
        empty={`${label}에 확인된 고정비 지출이 없어요.`}
        rows={pickCardRows(items, 'OUT', FIXED_COST_CATEGORIES)}
      />
      <TransactionCard
        title={`${label} 정산 입금`}
        direction="IN"
        countLabel="입금"
        empty={`${label}에 확인된 정산 입금이 없어요.`}
        rows={pickCardRows(items, 'IN', SETTLEMENT_CATEGORIES)}
      />
    </div>
  )
}

function TransactionCard({
  title,
  direction,
  countLabel,
  empty,
  rows,
}: {
  title: string
  direction: 'IN' | 'OUT'
  countLabel: string
  empty: string
  rows: ObservedTransaction[]
}) {
  const sum = rows.reduce((acc, row) => acc + row.amount, 0)
  const sign = direction === 'OUT' ? '-' : '+'
  const shown = rows.slice(0, CARD_ROW_LIMIT)
  return (
    <section className={styles.scheduleCard} aria-label={title}>
      <div className={styles.scheduleHead}>
        <h3>{title}</h3>
        {rows.length > 0 && (
          <>
            <span className={styles.note}>
              {countLabel} {rows.length.toLocaleString('ko-KR')}건
            </span>
            <strong className={direction === 'OUT' ? styles.moneyOut : styles.moneyIn}>
              {money(sum)}
            </strong>
          </>
        )}
      </div>
      {shown.length ? (
        <ul className={styles.scheduleRows}>
          {shown.map((row, index) => (
            <li key={row.id ?? `${row.date}:${index}`}>
              <span className={styles.scheduleWhen}>
                <b>{shortDate(row.date)}</b>
                <small>완료</small>
              </span>
              <span className={styles.scheduleWhat}>
                <span>{row.displayName ?? '표시명 미제공'}</span>
                <small>{cardCategoryLabel(row.category)}</small>
              </span>
              <strong className={direction === 'OUT' ? undefined : styles.moneyIn}>
                {sign}
                {money(row.amount)}
              </strong>
            </li>
          ))}
        </ul>
      ) : (
        <p className={styles.note}>{empty}</p>
      )}
      {rows.length > shown.length && (
        <p className={styles.note}>
          금액이 큰 {shown.length}건만 보여 드려요. 나머지는 자세히 확인하기에서 볼 수 있어요.
        </p>
      )}
    </section>
  )
}
