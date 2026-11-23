import { useEffect, useRef, useState } from 'react'
import { useQuery, useQueries } from '@tanstack/react-query'
import { ApiError } from '@/shared/api/client'
import { useSession } from '@/features/auth'
import { businessApi, useSelectedBusiness } from '@/features/business'
import { transactionReviewApi } from './api'
import { ClassifyDialog } from './ClassifyDialog'
import { categoryLabels, readablePosSale, transactionCategories } from './model'
import type { ListFilters, Scope, Transaction } from './model'
import './transaction-review.css'

const transactionTime = (value: string | null) =>
  value
    ? new Intl.DateTimeFormat('ko-KR', {
        timeZone: 'Asia/Seoul',
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
      }).format(new Date(value))
    : '날짜 정보 없음'
/* 접힌 목록 안에서는 같은 달 거래가 줄줄이 붙는다. 프로토타입처럼 월.일만 쓴다. */
const shortDate = (value: string | null) =>
  value
    ? new Intl.DateTimeFormat('ko-KR', {
        timeZone: 'Asia/Seoul',
        month: '2-digit',
        day: '2-digit',
      })
        .format(new Date(value))
        .replace(/[.\s]+$/, '')
        .replace(/\.\s*/g, '.')
    : '—'
/* 거래처가 비어도 제공자 적요는 대부분 있다 (TX-01). 이름을 지어내지 않고
   counterparty -> description -> memo 순으로 있는 것을 쓴다. */
const counterpartyOf = (row: Transaction) =>
  readablePosSale(row.counterparty ?? row.description ?? row.memo ?? '거래처 정보 없음')
const won = (value: number) => value.toLocaleString('ko-KR')
const signedWon = (direction: 'IN' | 'OUT', amount: number) =>
  `${direction === 'IN' ? '+' : '-'}${won(amount)}원`

/* 프로토타입은 화면 전체가 하나의 기본 조회다. 미분류는 위에서 먼저 처리하고
   분류된 거래는 아래 두 칸에 모인다 — 처음부터 미분류만 걸러 놓으면 아래가 늘 빈다. */
const defaults: ListFilters = { excluded: false, page: 0, size: 20 }
const message = (error: unknown) =>
  error instanceof ApiError
    ? error.body.message
    : error instanceof Error
      ? error.message
      : '거래 정보를 다시 확인해 주세요.'
const eventTypeLabel = (value: string) =>
  ({
    BANK_TRANSACTION: '계좌 거래',
    POS_SALE: 'POS 매출',
    SETTLEMENT: '정산',
    PAYROLL: '급여',
    RENT: '임대료',
    UTILITY: '공과금',
    MATERIAL: '식자재',
    LOAN_REPAYMENT: '대출 상환',
    TAX: '세금',
    EQUIPMENT: '장비',
    INTERNAL_TRANSFER: '내부 이체',
    OWNER_INJECTION: '사장님 입금',
    OWNER_WITHDRAWAL: '사장님 출금',
    USER_PLANNED: '사용자 예정',
  })[value] ?? value
const sourceTypeLabel = (value: string) =>
  ({
    BANK: '계좌',
    POS: 'POS',
    SETTLEMENT_FILE: '정산 파일',
    LOAN: '대출',
    USER: '사용자 입력',
    SCENARIO: '시나리오',
  })[value] ?? value

/* 같은 거래처·같은 분류끼리 묶는다. 합계와 건수는 **지금 조회한 목록**의 것이다 —
   서버는 거래처 단위 집계를 주지 않는다. 라벨에서도 그렇게 말한다 (S15P21A308-482). */
type Group = {
  key: string
  label: string
  category: Transaction['category']
  sourceType: string
  total: number
  rows: Transaction[]
}
function groupRows(rows: Transaction[]): Group[] {
  const groups = new Map<string, Group>()
  for (const row of rows) {
    const label = counterpartyOf(row)
    const key = `${label}|${row.category}`
    const found = groups.get(key)
    if (found) {
      found.total += row.amount
      found.rows.push(row)
    } else
      groups.set(key, {
        key,
        label,
        category: row.category,
        sourceType: row.sourceType,
        total: row.amount,
        rows: [row],
      })
  }
  return [...groups.values()].sort((a, b) => b.total - a.total)
}

export function PrototypeTransactionReview({
  onBack,
  onDashboard,
}: {
  onBack?: () => void
  onDashboard?: () => void
}) {
  const userId = useSession((s) => s.user?.userId)
  const authenticated = useSession((s) => !!s.accessToken)
  const businessId = useSelectedBusiness((s) => s.businessId)
  const businesses = useQuery({
    queryKey: ['transaction-review-businesses', userId, businessId],
    queryFn: ({ signal }) => businessApi.listAll(signal),
    enabled: authenticated && !!userId && !!businessId,
    retry: false,
    staleTime: 0,
  })
  const storeId = businesses.data?.content.find((b) => b.businessId === businessId)?.primaryStoreId
  const scope =
    authenticated && userId && businessId && storeId && !businesses.isFetching && !businesses.error
      ? { businessId, storeId, contextKey: userId }
      : undefined
  return (
    <TransactionReview
      scope={scope}
      scopeLoading={businesses.isFetching}
      scopeError={businesses.error}
      onBack={onBack}
      onDashboard={onDashboard}
    />
  )
}

type ReviewProps = {
  scope?: Scope
  scopeLoading?: boolean
  scopeError?: unknown
  onBack?: () => void
  onDashboard?: () => void
}
export function TransactionReview(props: ReviewProps) {
  const scope = props.scope
  return (
    <ScopedTransactionReview
      key={scope ? `${scope.contextKey}:${scope.businessId}:${scope.storeId}` : 'no-scope'}
      {...props}
    />
  )
}
function ScopedTransactionReview({
  scope,
  scopeLoading = false,
  scopeError,
  onBack,
  onDashboard,
}: ReviewProps) {
  const [pages, setPages] = useState({ UNKNOWN: 0, IN: 0, OUT: 0 })
  const [selected, setSelected] = useState<{ row: Transaction; scopeKey: string } | null>(null)
  const [refresh, setRefresh] = useState(0)
  const [savedNotice, setSavedNotice] = useState<string | null>(null)
  const [readbackError, setReadbackError] = useState<string | null>(null)
  const [openGroup, setOpenGroup] = useState<string | null>(null)
  const scopeKey = scope ? `${scope.contextKey}:${scope.businessId}:${scope.storeId}` : null
  const viewActive = useRef(true)
  useEffect(() => {
    viewActive.current = true
    return () => {
      viewActive.current = false
    }
  }, [])
  const list = useQuery({
    queryKey: ['transaction-review-list', scopeKey, refresh],
    queryFn: ({ signal }) =>
      transactionReviewApi.list(scope as Scope, { ...defaults, size: 1 }, signal),
    enabled: !!scope,
    retry: false,
    staleTime: 0,
  })
  const sections = ['UNKNOWN', 'IN', 'OUT'] as const
  const sectionLists = useQueries({
    queries: sections.map((section) => {
      const filters: ListFilters = {
        ...defaults,
        page: pages[section],
        ...(section === 'UNKNOWN'
          ? { category: ['UNKNOWN'] as Transaction['category'][] }
          : {
              direction: section,
              category: transactionCategories.filter((c) => c !== 'UNKNOWN'),
            }),
      }
      return {
        queryKey: ['transaction-review-section', scopeKey, section, pages[section], refresh],
        queryFn: ({ signal }: { signal: AbortSignal }) =>
          transactionReviewApi.list(scope as Scope, filters, signal),
        enabled: !!scope,
        retry: false,
        staleTime: 0,
      }
    }),
  })
  const reload = () => {
    setPages({ UNKNOWN: 0, IN: 0, OUT: 0 })
    setRefresh((n) => n + 1)
  }
  const open = (row: Transaction) => setSelected({ row, scopeKey: scopeKey as string })
  const unclassified = (sectionLists[0]!.data?.content ?? []).filter(
    (row) => row.category === 'UNKNOWN',
  )
  const pageControls = (index: number) => {
    const result = sectionLists[index]!
    const data = result.data
    const section = sections[index]!
    if (!data || data.page.totalPages <= 1) return null
    return (
      <div className="tr-pages">
        <button
          type="button"
          className="tr-btn tr-btn-sm"
          disabled={result.isFetching || pages[section] === 0}
          onClick={() => setPages((p) => ({ ...p, [section]: p[section] - 1 }))}
        >
          ‹ 이전
        </button>
        <span>
          {data.page.number + 1} / {data.page.totalPages}
        </span>
        <button
          type="button"
          className="tr-btn tr-btn-sm"
          disabled={result.isFetching || !data.page.hasNext}
          onClick={() => setPages((p) => ({ ...p, [section]: p[section] + 1 }))}
        >
          다음 ›
        </button>
      </div>
    )
  }
  const sectionStatus = (index: number) => {
    const result = sectionLists[index]!
    if (result.error)
      return (
        <p role="alert" className="tr-notice">
          {message(result.error)}{' '}
          <button type="button" className="tr-btn tr-btn-sm" onClick={() => void result.refetch()}>
            다시 시도
          </button>
        </p>
      )
    if (result.isFetching)
      return (
        <p role="status" className="tr-notice">
          거래를 불러오는 중입니다.
        </p>
      )
    return null
  }
  return (
    <section className="tr" aria-label="거래 확인">
      <header className="tr-head">
        <div className="tr-head-copy">
          <h2>분류한 거래 확인하기</h2>
          <p>연결한 계좌·카드의 거래내역을 가져왔어요. 분류를 확인하고 수정해 주세요.</p>
        </div>
        <div className="tr-actions">
          <button type="button" className="tr-btn" onClick={onBack}>
            ‹ 뒤로가기
          </button>
          {onDashboard && (
            <button type="button" className="tr-btn tr-btn-primary" onClick={onDashboard}>
              대시보드로 가기 ›
            </button>
          )}
        </div>
      </header>
      {scopeLoading && (
        <p role="status" className="tr-notice">
          선택한 가게의 매장 정보를 확인하고 있습니다.
        </p>
      )}
      {!!scopeError && (
        <p role="alert" className="tr-notice">
          {message(scopeError)}
        </p>
      )}
      {!scope && !scopeLoading && !scopeError && (
        <p className="tr-notice">
          로그인하고 분석할 가게를 선택하면 실제 거래를 확인할 수 있습니다. 아직 거래를 조회하거나
          저장하지 않았습니다.
        </p>
      )}
      {scope && (
        <>
          {list.isFetching && (
            <p role="status" className="tr-notice">
              거래를 불러오는 중입니다.
            </p>
          )}
          {list.error && (
            <p role="alert" className="tr-notice">
              {message(list.error)}{' '}
              <button type="button" className="tr-btn tr-btn-sm" onClick={reload}>
                다시 시도
              </button>
            </p>
          )}
          {savedNotice && (
            <p role="status" className="tr-notice">
              {savedNotice}
            </p>
          )}
          {readbackError && (
            <p role="alert" className="tr-notice">
              {readbackError}
            </p>
          )}
          {list.data && (
            <>
              <div className="tr-kpis">
                <div>
                  <span>들어온 돈</span>
                  <strong className="tr-in">{won(list.data.summary.totalIn)}원</strong>
                </div>
                <div>
                  <span>나간 돈</span>
                  <strong className="tr-out">{won(list.data.summary.totalOut)}원</strong>
                </div>
                <div>
                  <span>미분류</span>
                  <strong>{list.data.summary.unclassifiedCount}건</strong>
                </div>
              </div>
              {unclassified.length > 0 && (
                <section className="tr-priority" aria-label="먼저 확인할 거래">
                  <p className="tr-priority-head">
                    <strong>먼저 확인해주세요</strong>
                    <span className="tr-count">
                      {sectionLists[0]!.data?.page.totalElements ?? unclassified.length}
                    </span>
                  </p>
                  {unclassified.map((row) => (
                    <div className="tr-priority-row" key={row.eventId}>
                      <span className="tr-priority-copy">
                        <strong>{counterpartyOf(row)}</strong>
                        <small>
                          {transactionTime(row.occurredAt ?? row.expectedAt)} ·{' '}
                          {/* 계좌 출처의 계좌 거래는 같은 말을 두 번 적지 않는다. POS·정산 구분은 그대로 둔다. */}
                          {row.sourceType === 'BANK' && row.eventType === 'BANK_TRANSACTION'
                            ? sourceTypeLabel(row.sourceType)
                            : `${sourceTypeLabel(row.sourceType)} · ${eventTypeLabel(row.eventType)}`}
                        </small>
                      </span>
                      {row.excluded && <em className="tr-flag">분석 제외</em>}
                      <span className={`tr-money ${row.direction === 'IN' ? 'tr-in' : 'tr-out'}`}>
                        {signedWon(row.direction, row.amount)}
                      </span>
                      <button type="button" className="tr-btn tr-btn-sm" onClick={() => open(row)}>
                        분류하기
                      </button>
                    </div>
                  ))}
                  {pageControls(0)}
                </section>
              )}
              {sectionStatus(0)}
              <div className="tr-columns">
                {(
                  [
                    ['들어오는 돈', 'IN'],
                    ['나가는 돈', 'OUT'],
                  ] as const
                ).map(([title, direction], index) => {
                  const result = sectionLists[index + 1]!
                  const groups = groupRows(
                    (result.data?.content ?? []).filter(
                      (row) => row.direction === direction && row.category !== 'UNKNOWN',
                    ),
                  )
                  return (
                    <section
                      aria-label={title}
                      className={`tr-column ${direction === 'IN' ? 'tr-column-in' : 'tr-column-out'}`}
                      key={direction}
                    >
                      <h3>
                        {title}
                        <span>{result.data?.page.totalElements ?? '—'}</span>
                      </h3>
                      {sectionStatus(index + 1)}
                      {groups.map((group) => {
                        const expanded = openGroup === direction + group.key
                        return (
                          <div className="tr-group" key={group.key}>
                            <button
                              type="button"
                              className="tr-group-head"
                              aria-expanded={expanded}
                              onClick={() => setOpenGroup(expanded ? null : direction + group.key)}
                            >
                              <span className="tr-group-copy">
                                <span className="tr-group-title">
                                  <strong>{group.label}</strong>
                                  {direction === 'OUT' && (
                                    <span className="tr-cost-category" data-category={group.category} aria-label={`비용 성격: ${categoryLabels[group.category]}`}>
                                      {categoryLabels[group.category]}
                                    </span>
                                  )}
                                </span>
                                <small>
                                  {direction === 'IN' ? `${categoryLabels[group.category]} · ` : ''}이 목록 {group.rows.length}건 ·{' '}
                                  {sourceTypeLabel(group.sourceType)}
                                </small>
                              </span>
                              <span
                                className={`tr-money ${direction === 'IN' ? 'tr-in' : 'tr-out'}`}
                              >
                                {signedWon(direction, group.total)}
                              </span>
                              <span className="tr-chevron" aria-hidden="true">
                                ⌄
                              </span>
                            </button>
                            {expanded && (
                              <div className="tr-group-body">
                                {group.rows.map((row) => (
                                  <div className="tr-txn" key={row.eventId}>
                                    <span className="tr-txn-date">
                                      {shortDate(row.occurredAt ?? row.expectedAt)}
                                    </span>
                                    <span className="tr-txn-name">
                                      {row.memo ?? eventTypeLabel(row.eventType)}
                                    </span>
                                    {row.excluded && <em className="tr-flag">분석 제외</em>}
                                    <span className="tr-txn-amount">
                                      {signedWon(row.direction, row.amount)}
                                    </span>
                                    <button
                                      type="button"
                                      className="tr-link"
                                      onClick={() => open(row)}
                                    >
                                      수정
                                    </button>
                                  </div>
                                ))}
                              </div>
                            )}
                          </div>
                        )
                      })}
                      <span className="tr-column-end" />
                      {pageControls(index + 1)}
                    </section>
                  )
                })}
              </div>
            </>
          )}
          {selected && selected.scopeKey === scopeKey && (
            <ClassifyDialog
              key={scopeKey}
              scope={scope}
              row={selected.row}
              onClose={() => setSelected(null)}
              onUncertain={(eventId) => {
                setSelected(null)
                setSavedNotice(
                  '응답을 확인하지 못했습니다. 자동 재전송하지 않고 거래와 목록을 다시 확인합니다.',
                )
                setReadbackError(null)
                reload()
                void transactionReviewApi.exact(scope, eventId).catch((error) => {
                  if (viewActive.current)
                    setReadbackError(
                      `저장 응답 이후 거래를 다시 확인하지 못했습니다. ${message(error)}`,
                    )
                })
              }}
              onSaved={() => {
                setSelected(null)
                setSavedNotice(null)
                setReadbackError(null)
                reload()
              }}
            />
          )}
        </>
      )}
    </section>
  )
}
