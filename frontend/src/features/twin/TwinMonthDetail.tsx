import { useState } from 'react'
import { categoryLabels } from '@/features/transaction-review/model'
import { useQuery } from '@tanstack/react-query'
import { twinApi } from './api'
import { useTwinScope } from './useTwin'
import { analysisDateLabel, money, twinScopeKey } from './model'
import type { MonthCursor } from './monthSelection'
import styles from './twin.module.css'

const monthCategoryLabels: Record<string, string> = {
  ...categoryLabels,
  OPERATING_INCOME: '영업수입',
  RENT: '임대료',
  OTHER: '기타',
}

export function TwinMonthDetail({
  cursor,
  onBack,
  onGoTab,
  onSettlement,
}: {
  cursor?: MonthCursor
  onBack: () => void
  onGoTab?: (tab: string) => void
  onSettlement?: () => void
}) {
  const { scope, pending } = useTwinScope()
  const identity = cursor ? `${twinScopeKey(cursor.scope)}:${cursor.version}:${cursor.month}` : ''
  // A new cursor owns its filter/page; never carry paging from another month or store.
  return (
    <MonthContent
      key={identity}
      cursor={cursor}
      allowed={!!scope && !!cursor && twinScopeKey(scope) === twinScopeKey(cursor.scope)}
      pendingScope={pending}
      onBack={onBack}
      onGoTab={onGoTab}
      onSettlement={onSettlement}
    />
  )
}
function MonthContent({
  cursor,
  allowed,
  pendingScope,
  onBack,
  onGoTab,
  onSettlement,
}: {
  cursor?: MonthCursor
  allowed: boolean
  pendingScope: boolean
  onBack: () => void
  onGoTab?: (tab: string) => void
  onSettlement?: () => void
}) {
  const [direction, setDirection] = useState<'ALL' | 'IN' | 'OUT'>('ALL')
  const [page, setPage] = useState(1)
  const query = useQuery({
    queryKey: ['twin-month', cursor, direction, page],
    enabled: allowed,
    retry: false,
    queryFn: ({ signal }) =>
      twinApi.month(cursor!.scope, cursor!.version, cursor!.month, direction, page, signal),
  })
  const data = allowed && !query.error ? query.data : undefined
  const pages = data?.totalPages ?? 0
  return (
    <div className={styles.monthDetail}>
      <div className={styles.detailTabs}>
        {['요약 리포트', '돈 흐름', '평소와 다른 점'].map((tab) => (
          <button
            key={tab}
            className={styles.detailTab}
            aria-current={tab === '돈 흐름' ? 'page' : undefined}
            onClick={() => onGoTab?.(tab)}
          >
            {tab}
          </button>
        ))}
      </div>
      <div className={styles.section}>
        <button className={styles.detailBack} onClick={onBack}>
          <span aria-hidden="true">‹</span>돌아가기
        </button>
        <h1 className={styles.heading}>
          {cursor ? `${cursor.month} 거래 내역` : '이번 달 거래 내역'}
        </h1>
        {cursor && (
          <p className={styles.note}>
            {data?.asOf
              ? `${analysisDateLabel(data.asOf) ?? data.asOf.slice(0, 10)} 분석 기준`
              : '분석 날짜 확인 중'}
          </p>
        )}
        <button
          className={styles.retry}
          disabled={!allowed || !onSettlement}
          onClick={onSettlement}
        >
          정산·입금 확인
        </button>
      </div>
      <div className={styles.detailSummary}>
        {[
          ['들어온 돈', money(data?.summary.cashIn), 'var(--money-in)'],
          ['나간 돈', money(data?.summary.cashOut), 'var(--money-out)'],
          ['순현금흐름', money(data?.summary.netCashFlow), 'var(--text-title)'],
          [
            '거래 건수',
            data ? `${data.summary.transactionCount.toLocaleString()}건` : '자료 부족',
            'var(--text-title)',
          ],
        ].map(([label, value, color]) => (
          <div key={label}>
            <span className={styles.note}>{label}</span>
            <strong style={{ color }}>{value}</strong>
          </div>
        ))}
      </div>
      <div>
        <div className={styles.detailFilters}>
          {(
            [
              ['ALL', '전체'],
              ['IN', '들어온 돈'],
              ['OUT', '나간 돈'],
            ] as const
          ).map(([value, label]) => (
            <button
              key={value}
              disabled={!allowed}
              aria-pressed={direction === value}
              onClick={() => {
                setDirection(value)
                setPage(1)
              }}
            >
              {label}
            </button>
          ))}
        </div>
        <div className={styles.scroll}>
          <div className={styles.detailTable} role="table" aria-label="동결 거래 내역">
            <div role="row" className={styles.detailRow}>
              <span role="columnheader">날짜</span>
              <span role="columnheader">내역</span>
              <span role="columnheader">분류</span>
              <span role="columnheader">금액</span>
              <span />
            </div>
            {data?.items.map((row, i) => (
              <div role="row" key={row.id ?? `${page}:${i}`} className={styles.detailRow}>
                <span role="cell" className={styles.note}>
                  {row.date.slice(5).replace('-', '.')}
                </span>
                <span role="cell">
                  <strong>{row.displayName ?? '표시명 미제공'}</strong>
                </span>
                <span role="cell">
                  {row.category == null
                    ? '분류 미제공'
                    : (monthCategoryLabels[row.category] ?? '분류 확인 필요')}
                </span>
                <span
                  role="cell"
                  style={{
                    color: row.direction === 'IN' ? 'var(--money-in)' : 'var(--text-title)',
                  }}
                >
                  {row.direction === 'IN' ? '+' : '−'}
                  {money(row.amount)}
                </span>
                <span />
              </div>
            ))}
          </div>
        </div>
        {!allowed && !pendingScope && (
          <p role="status" className={styles.detailMessage}>
            진단에서 월을 다시 선택해 주세요. 해당 가게의 분석 자료로 거래를 확인할 수 있어요.
          </p>
        )}
        {(pendingScope || (allowed && query.isPending)) && (
          <p role="status" className={styles.detailMessage}>
            거래 근거를 불러오고 있어요.
          </p>
        )}
        {allowed && query.error && (
          <p role="alert" className={styles.detailMessage}>
            거래 근거를 불러오지 못했어요.{' '}
            <button className={styles.retry} onClick={() => void query.refetch()}>
              다시 불러오기
            </button>
          </p>
        )}
        {data?.items.length === 0 && (
          <p className={styles.detailMessage}>이 달에는 선택한 조건의 거래가 없어요.</p>
        )}
        <div className={styles.detailPaging}>
          <span className={styles.note}>
            {data
              ? `전체 ${data.totalElements}건 중 ${data.totalElements ? (page - 1) * 8 + 1 : 0}–${Math.min(page * 8, data.totalElements)}건`
              : '거래 내역 확인 전'}
          </span>
          <div>
            <button
              aria-label="이전 페이지"
              disabled={!data || page <= 1}
              onClick={() => setPage(page - 1)}
            >
              ‹
            </button>
            {Array.from(
              { length: Math.min(5, pages) },
              (_, i) => Math.min(Math.max(1, page - 2), Math.max(1, pages - 4)) + i,
            ).map((p) => (
              <button
                key={p}
                aria-current={p === page ? 'page' : undefined}
                onClick={() => setPage(p)}
              >
                {p}
              </button>
            ))}
            <button
              aria-label="다음 페이지"
              disabled={!data || page >= pages}
              onClick={() => setPage(page + 1)}
            >
              ›
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
