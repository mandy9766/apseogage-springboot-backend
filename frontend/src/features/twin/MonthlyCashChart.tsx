import styles from './twin.module.css'
import { monthLabel } from './model'

type Month = { month?: string; cashIn?: number | null }
const units = (value: number) => Math.floor(value / 10000).toLocaleString('ko-KR')

/** v7 monthly bars, using only observed values; missing months are never zero-filled. */
export function MonthlyCashChart({
  months,
  baseMonth,
  onSelect,
}: {
  months: Month[]
  baseMonth?: string
  onSelect: (month: string) => void
}) {
  const observed = months.filter((m): m is Month & { cashIn: number } => m.cashIn != null)
  const max = Math.max(1, ...observed.map((m) => m.cashIn))
  const peak = observed.length
    ? observed.reduce((a, b) => (b.cashIn > a.cashIn ? b : a))
    : undefined
  const low =
    observed.length > 1 ? observed.reduce((a, b) => (b.cashIn < a.cashIn ? b : a)) : undefined
  return (
    <div className={styles.chartScroll}>
      <div className={styles.bars}>
        {months.map((m, i) => {
          const now = m.month === baseMonth
          const mark =
            m === peak ? ['최고', 'var(--brand)'] : m === low ? ['최저', 'var(--blue-500)'] : null
          return (
            <button
              type="button"
              key={m.month ?? i}
              className={styles.bar}
              disabled={!m.month}
              aria-label={`${m.month} 돈 흐름 보기`}
              title={`${m.month} 돈 흐름 보기`}
              onClick={() => m.month && onSelect(m.month)}
            >
              {mark && (
                <span className={styles.barMark} style={{ background: mark[1] }}>
                  {mark[0]}
                </span>
              )}
              <span>{m.cashIn == null ? '자료 부족' : units(m.cashIn)}</span>
              <i
                style={{
                  height: m.cashIn == null ? 0 : Math.max(0, Math.round((m.cashIn / max) * 104)),
                  background: mark?.[1] ?? (now ? 'var(--ink-900)' : 'var(--ink-300)'),
                }}
              />
              <span>
                {m.month ? monthLabel(m.month) : '월 확인 전'}
                {now ? ' · 이번 달' : ''}
              </span>
            </button>
          )
        })}
        {!months.length && <p className={styles.note}>월별로 들어온 돈을 확인할 수 없어요.</p>}
      </div>
    </div>
  )
}
