import { categoryLabels } from '@/features/transaction-review/model'
import { money, type TwinDiagnostic } from './model'
import styles from './twin.module.css'

/** 분류별 지출을 가로 막대 목록으로 보여준다. 막대 폭은 합계 대비 비중이다 (S15P21A308-491). */
export function DiagnosticCostChart({
  diagnostic: d,
  label = '월평균 지출의 분류별 구성',
  emptyLabel,
}: {
  diagnostic?: TwinDiagnostic
  label?: string
  emptyLabel?: string
}) {
  const rows = d?.monthlyAverageCashOutByCategory
  if (rows == null)
    return (
      <div className={styles.emptyChart}>
        <p className={styles.note}>
          {rows === null
            ? d?.monthlyAverageCashOut != null
              ? '저장된 분석에서 비용 분류의 집계 근거를 확인할 수 없어요.'
              : '비용 구성을 계산할 완료 월이 없어요.'
            : '분류별 집계 미제공'}
        </p>
      </div>
    )
  if (!rows.length)
    return (
      <div className={styles.emptyChart}>
        <p className={styles.note}>
          {emptyLabel ??
            (d?.monthlyAverageCashOut === 0
              ? '완료된 달에 나간 돈이 없어요.'
              : '비용 집계를 확인할 수 없어요.')}
        </p>
      </div>
    )
  const total = d?.monthlyAverageCashOut
  const max = Math.max(1, ...rows.map((row) => row.monthlyAverage))
  // 합계가 없으면 가장 큰 항목을 100% 로 두고 비중 숫자는 표시하지 않는다.
  const share = (value: number) => (total != null && total > 0 ? value / total : value / max)
  return (
    <div className={styles.costList} role="list" aria-label={label}>
      {rows.map((row, i) => (
        <div
          className={styles.costRow}
          key={row.category}
          role="listitem"
          aria-label={`${categoryLabels[row.category]} ${money(row.monthlyAverage)}`}
        >
          <span className={styles.costName}>{categoryLabels[row.category]}</span>
          <span className={styles.costTrack}>
            <span
              className={styles.costFill}
              style={{
                width: `${Math.min(100, Math.max(0, share(row.monthlyAverage) * 100))}%`,
                background: i === 0 ? 'var(--ink-900)' : 'var(--ink-300)',
              }}
            />
          </span>
          <span className={styles.costPct}>
            {total != null && total > 0
              ? `${Math.round((row.monthlyAverage / total) * 100)}%`
              : '비중 확인 전'}
          </span>
          <strong className={styles.costAmount}>{money(row.monthlyAverage)}</strong>
          <small className={styles.costCount}>
            {row.transactionCount.toLocaleString('ko-KR')}건
          </small>
        </div>
      ))}
    </div>
  )
}
