import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import * as Dialog from '@radix-ui/react-dialog'
import { ApiError } from '@/shared/api/client'
import { useTwinScope } from '@/features/twin/useTwin'
import { twinScopeKey } from '@/features/twin/model'
import {
  settlementApi,
  type Settlement,
  type Reconciliation,
  type Scope,
  type Filters,
  type LinkInput,
} from './api'
import styles from '@/features/twin/twin.module.css'
import local from './settlement.module.css'

const won = (v: number | null | undefined) =>
  v == null ? '확인 전' : v.toLocaleString('ko-KR') + '원'
const days = (v: number | null | undefined) => (v == null ? '확인 전' : v + '일')
const channel = (v: string | null) =>
  ({ CARD: '카드', DELIVERY: '배달', EASY_PAY: '간편결제' })[v ?? ''] ?? '출처 미제공'
const statusName = (v: Settlement['reconciliationStatus']) =>
  ({
    MATCHED: '입금 확인됨',
    PENDING: '정산 대기',
    UNMATCHED: '입금 확인 전',
    AMOUNT_MISMATCH: '금액 차이 확인 필요',
    DELAYED: '입금 지연',
    PARTIAL: '일부 입금',
  })[v]
const time = (v: string) =>
  new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(new Date(v))
const message = (e: unknown) =>
  e instanceof ApiError ? e.body.message : '조회 결과를 확인하지 못했어요. 다시 시도해 주세요.'

type Props = {
  scope?: Scope
  onBack: () => void
  onRebuild: () => void
  onGoTab?: (tab: string) => void
}
export function PrototypeSettlementReview({
  enabled = true,
  ...props
}: Omit<Props, 'scope'> & { enabled?: boolean }) {
  const { scope, pending, businesses } = useTwinScope(enabled)
  return (
    <>
      {pending && <p role="status">선택한 가게를 확인하고 있어요.</p>}
      {businesses.error && (
        <p role="alert">
          가게 정보를 불러오지 못했어요.{' '}
          <button onClick={() => void businesses.refetch()}>다시 확인</button>
        </p>
      )}
      <SettlementReview {...props} scope={scope} />
    </>
  )
}
export function SettlementReview(props: Props) {
  return <ScopedReview key={props.scope ? twinScopeKey(props.scope) : 'no-scope'} {...props} />
}
function ScopedReview({ scope, onBack, onRebuild, onGoTab }: Props) {
  const [tab, setTab] = useState<'settlements' | 'reconciliations'>('settlements')
  const [filters, setFilters] = useState<Filters>({})
  const [draft, setDraft] = useState<Filters>({})
  const [invalid, setInvalid] = useState(false)
  const [status, setStatus] = useState<'' | 'MATCHED' | 'UNMATCHED'>('UNMATCHED')
  const [page, setPage] = useState(1)
  const [detail, setDetail] = useState<Settlement>()
  const [selected, setSelected] = useState<Reconciliation>()
  const [notice, setNotice] = useState('')
  const client = useQueryClient()
  const scopeKey = scope ? twinScopeKey(scope) : ''
  // Survive dialog closing/reopening after uncertain responses; cleared only after known completion.
  const [attempts] = useState(() => new Map<string, string>())
  const settlements = useQuery({
    queryKey: ['settlement-review', scopeKey, 'settlements', filters],
    queryFn: ({ signal }) => settlementApi.settlements(scope!, filters, signal),
    enabled: !!scope && tab === 'settlements',
    retry: false,
    refetchOnWindowFocus: false,
  })
  const reconciliations = useQuery({
    queryKey: ['settlement-review', scopeKey, 'reconciliations', status],
    queryFn: ({ signal }) => settlementApi.reconciliations(scope!, status || undefined, signal),
    enabled: !!scope && tab === 'reconciliations',
    retry: false,
    refetchOnWindowFocus: false,
  })
  const query = tab === 'settlements' ? settlements : reconciliations
  const current = scope && !query.error && !query.isFetching ? query.data : undefined
  const summary =
    scope && tab === 'settlements' && !settlements.error && !settlements.isFetching
      ? settlements.data?.summary
      : undefined
  const rows = current?.content ?? []
  const pages = Math.max(1, Math.ceil(rows.length / 8))
  const visiblePage = Math.min(page, pages)
  const changed = (text: string) => {
    setSelected(undefined)
    setNotice(text)
    attempts.clear()
    void client.invalidateQueries({ queryKey: ['settlement-review', scopeKey] })
    // Frozen Twin queries are deliberately not rewritten from mutable settlement responses.
  }
  const switchTab = (next: typeof tab) => {
    setTab(next)
    setPage(1)
    setInvalid(false)
  }
  return (
    <section className={styles.monthDetail} aria-label="정산·입금 확인">
      <div className={styles.detailTabs}>
        {['요약 리포트', '돈 흐름', '평소와 다른 점'].map((t) => (
          <button
            key={t}
            className={styles.detailTab}
            aria-current={t === '돈 흐름' ? 'page' : undefined}
            onClick={() => onGoTab?.(t)}
          >
            {t}
          </button>
        ))}
      </div>
      <div className={styles.section}>
        <button className={styles.detailBack} onClick={onBack}>
          <span aria-hidden="true">‹</span>돌아가기
        </button>
        <h1 className={styles.heading}>매출·정산·입금 확인</h1>
        <p className={styles.note}>카드·배달 매출이 언제 통장에 들어오는지 확인해요.</p>
      </div>
      {!scope && (
        <p role="status" className={styles.note}>
          로그인하고 가게를 선택하면 정산 내역을 확인할 수 있어요.
        </p>
      )}
      {notice && (
        <div role="status" className={local.notice}>
          {notice}{' '}
          <button className={styles.retry} onClick={onRebuild}>
            새 분석 확인하기
          </button>
        </div>
      )}
      <div className={styles.detailFilters}>
        <button aria-pressed={tab === 'settlements'} onClick={() => switchTab('settlements')}>
          정산 현황
        </button>
        <button
          aria-pressed={tab === 'reconciliations'}
          onClick={() => switchTab('reconciliations')}
        >
          입금 연결 수정
        </button>
      </div>
      {tab === 'settlements' ? (
        <>
          <div className={styles.detailSummary}>
            {[
              ['정산 예정 합계', won(summary?.expectedTotal)],
              ['연결된 입금 합계', won(summary?.depositedTotal)],
              ['미확정 정산', summary ? summary.unmatchedCount + '건' : '확인 전'],
              ['평균 정산 시차', days(summary?.averageLagDays)],
            ].map(([k, v]) => (
              <div key={k}>
                <span className={styles.note}>{k}</span>
                <strong>{v}</strong>
              </div>
            ))}
          </div>
          <form
            className={local.filters}
            onSubmit={(e) => {
              e.preventDefault()
              if (draft.from && draft.to && draft.from > draft.to) {
                setInvalid(true)
                return
              }
              setInvalid(false)
              setFilters({ ...draft })
              setPage(1)
            }}
          >
            <label>
              매출 시작일
              <input
                type="date"
                value={draft.from ?? ''}
                onChange={(e) => setDraft({ ...draft, from: e.target.value })}
              />
            </label>
            <label>
              매출 종료일
              <input
                type="date"
                value={draft.to ?? ''}
                onChange={(e) => setDraft({ ...draft, to: e.target.value })}
              />
            </label>
            <label>
              결제 채널
              <select
                value={draft.platform ?? ''}
                onChange={(e) =>
                  setDraft({
                    ...draft,
                    platform: (e.target.value || undefined) as Filters['platform'],
                  })
                }
              >
                <option value="">전체</option>
                <option value="CARD">카드</option>
                <option value="DELIVERY">배달</option>
                <option value="EASY_PAY">간편결제</option>
              </select>
            </label>
            <button className={styles.button} disabled={!scope} type="submit">
              조회
            </button>
          </form>
          {invalid && <p role="alert">매출 시작일이 종료일보다 늦을 수 없어요.</p>}
          <p className={styles.note}>
            합계는 조회 기간 전체 기준이에요. 정산 시차는 매출일부터 입금일까지 걸린 날이에요.
          </p>
        </>
      ) : (
        <>
          <p className={styles.note}>
            전체 기간의 정산 예정 건을 확인해요. 미확정 연결은 먼저 해제한 뒤 후보를 다시 확인해
            주세요. 후보 점수는 확정 판정이 아니에요.
          </p>
          <label className={local.statusFilter}>
            입금 확인 상태{' '}
            <select
              value={status}
              onChange={(e) => {
                setStatus(e.target.value as typeof status)
                setPage(1)
              }}
            >
              <option value="UNMATCHED">입금 확인 전</option>
              <option value="MATCHED">입금 확인됨</option>
              <option value="">전체</option>
            </select>
          </label>
        </>
      )}
      <div className={styles.scroll}>
        <table className={local.table}>
          <caption className={local.srOnly}>
            {tab === 'settlements' ? '정산 현황' : '입금 연결 수정 목록'}
          </caption>
          <thead>
            <tr>
              <th>날짜</th>
              <th>내역 · 출처</th>
              <th>상태</th>
              <th>정산 예정액</th>
              <th>확인</th>
            </tr>
          </thead>
          <tbody>
            {rows.slice((visiblePage - 1) * 8, visiblePage * 8).map((row) =>
              'settlementId' in row ? (
                <tr key={row.settlementId}>
                  <td>{row.salesDate}</td>
                  <td>
                    <strong>{channel(row.platform)} 매출 정산</strong>
                    <small>POS 매출 → 정산 예정</small>
                  </td>
                  <td>{statusName(row.reconciliationStatus)}</td>
                  <td>{won(row.expectedSettlementAmount)}</td>
                  <td>
                    <button
                      className={styles.retry}
                      aria-label="정산 상세 보기"
                      onClick={() => setDetail(row)}
                    >
                      상세
                    </button>
                  </td>
                </tr>
              ) : (
                <tr key={row.eventId}>
                  <td>{row.expectedAt ?? '예정일 미제공'}</td>
                  <td>
                    <strong>{channel(row.platform)} 정산 예정</strong>
                  </td>
                  <td>
                    {row.status === 'MATCHED'
                      ? '입금 확인됨'
                      : row.reconciliationId
                        ? '연결 확인 필요'
                        : '입금 확인 전'}
                  </td>
                  <td>{won(row.amount)}</td>
                  <td>
                    {row.reconciliationId ? (
                      <button className={styles.retry} onClick={() => setSelected(row)}>
                        연결 해제
                      </button>
                    ) : row.side === 'EXPECTED' && row.candidateMatches.length ? (
                      <button className={styles.retry} onClick={() => setSelected(row)}>
                        입금 후보 확인
                      </button>
                    ) : (
                      <span className={styles.note}>연결 후보 없음</span>
                    )}
                  </td>
                </tr>
              ),
            )}
          </tbody>
        </table>
      </div>
      {scope && query.isFetching && (
        <p role="status" className={styles.note}>
          정산 자료를 불러오고 있어요.
        </p>
      )}
      {scope && query.error && (
        <p role="alert" className={styles.note}>
          {message(query.error)}{' '}
          <button className={styles.retry} onClick={() => void query.refetch()}>
            다시 조회
          </button>
        </p>
      )}
      {current && rows.length === 0 && (
        <p role="status" className={styles.note}>
          현재 조건에 해당하는 정산 내역이 없어요.
        </p>
      )}
      <div className={styles.detailPaging}>
        <span className={styles.note}>
          {current
            ? `전체 ${rows.length}건 중 ${rows.length ? (visiblePage - 1) * 8 + 1 : 0}–${Math.min(visiblePage * 8, rows.length)}건`
            : '조회 전'}
        </span>
        <div>
          <button
            aria-label="이전 페이지"
            disabled={!current || visiblePage <= 1}
            onClick={() => setPage(visiblePage - 1)}
          >
            ‹
          </button>
          <span>
            {visiblePage} / {pages}
          </span>
          <button
            aria-label="다음 페이지"
            disabled={!current || visiblePage >= pages}
            onClick={() => setPage(visiblePage + 1)}
          >
            ›
          </button>
        </div>
      </div>
      {detail && (
        <Modal
          title="정산 상세"
          onClose={() => setDetail(undefined)}
          description="매출과 실제 현금 입금을 구분해 확인해요."
        >
          <dl className={local.facts}>
            {[
              ['매출액', won(detail.grossSalesAmount)],
              ['공제액', won(detail.deductionAmount)],
              ['정산 예정액', won(detail.expectedSettlementAmount)],
              ['실제 입금액', won(detail.actualDepositAmount)],
              ['정산 차이 · 실제 − 예정', won(detail.settlementDiffAmount)],
              ['정산 시차 · 실제 입금일 − 매출일', days(detail.settlementLagDays)],
              ['매출일', detail.salesDate],
              ['정산 예정일', detail.expectedSettlementDate],
              ['실제 입금일', detail.actualDepositDate ?? '확인 전'],
              ['입금 확인 상태', statusName(detail.reconciliationStatus)],
            ].map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{v}</dd>
              </div>
            ))}
          </dl>
          <p className={styles.note}>
            수수료와 기타 공제를 나눌 자료가 없어 공제액에 함께 표시해요.{' '}
            {detail.cashFlowStatus === 'OBSERVED'
              ? '입금이 확인된 정산은 실제 통장 입금을 현금 기준으로 사용해요.'
              : '아직 입금이 확인되지 않았어요. 연결된 입금이 있어도 완료로 보지 않아요.'}
          </p>
        </Modal>
      )}
      {scope && selected && (
        <Correction
          key={selected.eventId + ':' + selected.reconciliationId}
          scope={scope}
          row={selected}
          attempts={attempts}
          onClose={() => setSelected(undefined)}
          onChanged={changed}
          onRefresh={() => void query.refetch()}
        />
      )}
    </section>
  )
}

export function Modal({
  title,
  description,
  children,
  onClose,
  busy = false,
}: {
  title: string
  description: string
  children: ReactNode
  onClose: () => void
  busy?: boolean
}) {
  const [returnFocus] = useState(() => document.activeElement)
  return (
    <Dialog.Root
      open
      onOpenChange={(open) => {
        if (!open && !busy) onClose()
      }}
    >
      <Dialog.Portal>
        <Dialog.Overlay className={local.overlay} />
        <Dialog.Content
          className={local.dialog}
          onCloseAutoFocus={(event) => {
            event.preventDefault()
            if (returnFocus instanceof HTMLElement && returnFocus.isConnected) returnFocus.focus()
          }}
          onEscapeKeyDown={(e) => {
            if (busy) e.preventDefault()
          }}
          onInteractOutside={(e) => {
            if (busy) e.preventDefault()
          }}
        >
          <div className={local.dialogHeader}>
            <Dialog.Title>{title}</Dialog.Title>
            <Dialog.Close disabled={busy} aria-label="닫기">
              ×
            </Dialog.Close>
          </div>
          <Dialog.Description className={styles.note}>{description}</Dialog.Description>
          {children}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
function Correction({
  scope,
  row,
  attempts,
  onClose,
  onChanged,
  onRefresh,
}: {
  scope: Scope
  row: Reconciliation
  attempts: Map<string, string>
  onClose: () => void
  onChanged: (message: string) => void
  onRefresh: () => void
}) {
  const [deposit, setDeposit] = useState('')
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [uncertain, setUncertain] = useState(false)
  const [reasonRequired, setReasonRequired] = useState(false)
  const controller = useRef<AbortController>()
  const frozen = useRef<{ input: LinkInput; key: string }>()
  const locked = useRef(false)
  useEffect(() => () => controller.current?.abort(), [])
  const unlink = row.reconciliationId != null
  const submit = async () => {
    if (locked.current) return
    if (!unlink && !deposit) return
    if (!unlink && reasonRequired && !reason.trim()) {
      setError('금액 차이를 확인한 연결 사유를 입력해 주세요.')
      return
    }
    locked.current = true
    setBusy(true)
    setError('')
    const abort = new AbortController()
    controller.current = abort
    try {
      if (unlink) {
        await settlementApi.unlink(scope, row.reconciliationId!, abort.signal)
        if (!abort.signal.aborted) onChanged('연결을 해제했어요. 새 분석이 필요해요.')
      } else {
        if (!uncertain || !frozen.current) {
          const input = {
            expectedEventId: row.eventId,
            depositEventId: deposit,
            ...(reason.trim() ? { reason: reason.trim() } : {}),
          }
          const signature = JSON.stringify(input)
          const key = attempts.get(signature) ?? crypto.randomUUID()
          attempts.set(signature, key)
          frozen.current = { input, key }
        }
        const { input, key } = frozen.current!
        const result = await settlementApi.link(scope, input, key, abort.signal)
        if (abort.signal.aborted) return
        onChanged(
          result.status === 'UNMATCHED'
            ? '이 요청의 연결은 이미 해제됐어요. 다시 조회했으며 새 연결은 별도로 확인해 주세요. 새 분석이 필요해요.'
            : result.twinRebuildRequired
              ? '입금을 연결했어요. 새 분석이 필요해요.'
              : '입금 연결 결과를 확인했어요.',
        )
      }
    } catch (e) {
      if (abort.signal.aborted) return
      if (
        unlink &&
        uncertain &&
        e instanceof ApiError &&
        e.status === 404 &&
        e.body.code === 'RECONCILIATION_NOT_FOUND'
      ) {
        onChanged(
          '연결이 이미 없거나 변경됐어요. 최신 내역을 확인하고 필요하면 새 분석을 시작해 주세요.',
        )
        return
      }
      const known = e instanceof ApiError && [400, 401, 403, 404, 409, 422].includes(e.status)
      setUncertain(!known)
      if (e instanceof ApiError && e.body.code === 'RECONCILIATION_AMOUNT_MISMATCH') {
        setReasonRequired(true)
        setError('금액 차이를 확인한 연결 사유를 입력해 주세요.')
      } else if (known) {
        setError(message(e))
        if (e.status === 409 || e.status === 404) onRefresh()
      } else setError('결과를 확인하지 못했어요. 같은 요청 다시 확인으로 중복 없이 확인해 주세요.')
    } finally {
      locked.current = false
      if (!abort.signal.aborted) setBusy(false)
    }
  }
  return (
    <Modal
      title={unlink ? '연결 해제 확인' : '입금 후보 확인'}
      busy={busy}
      onClose={onClose}
      description={
        unlink
          ? row.status === 'MATCHED'
            ? '확정된 연결을 해제하면 입금을 다시 확인해야 해요.'
            : '미확정 자동 연결을 해제한 뒤 입금 후보를 다시 확인할 수 있어요.'
          : '후보는 확정 입금이 아니에요. 원본 날짜와 금액을 확인한 뒤 직접 선택해 주세요.'
      }
    >
      <p className={local.notice}>
        {channel(row.platform)} · 정산 예정 {won(row.amount)} · {row.expectedAt ?? '예정일 미제공'}
      </p>
      {!unlink && (
        <>
          <fieldset disabled={busy || uncertain} className={local.candidates}>
            <legend>연결할 입금</legend>
            {row.candidateMatches.map((c) => (
              <label key={c.eventId}>
                <input
                  type="radio"
                  name="deposit"
                  value={c.eventId}
                  checked={deposit === c.eventId}
                  onChange={() => setDeposit(c.eventId)}
                />
                <span>
                  <strong>{won(c.amount)}</strong> · {time(c.occurredAt)}
                  <small>
                    후보 점수 {c.score.toFixed(2)} · 매출일부터 {days(c.lagDays)}
                  </small>
                </span>
              </label>
            ))}
          </fieldset>
          <label className={local.reason}>
            연결 사유
            <input
              maxLength={200}
              value={reason}
              disabled={busy || uncertain}
              onChange={(e) => setReason(e.target.value)}
              aria-required={reasonRequired}
            />
          </label>
          <p className={styles.note}>금액 차이가 허용 범위를 넘으면 사유가 필요해요. 최대 200자.</p>
        </>
      )}
      {error && <p role="alert">{error}</p>}
      <button
        className={styles.button}
        disabled={busy || (!unlink && !deposit)}
        onClick={() => void submit()}
      >
        {busy
          ? '결과 확인 중…'
          : uncertain
            ? '같은 요청 다시 확인'
            : unlink
              ? '해제 확인'
              : '선택한 입금 연결'}
      </button>
    </Modal>
  )
}
