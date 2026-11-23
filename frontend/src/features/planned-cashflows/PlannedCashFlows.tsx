import { useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { useQuery } from '@tanstack/react-query'
import { ApiError } from '@/shared/api/client'
import { transactionReviewApi } from '@/features/transaction-review/api'
import {
  categoryLabels,
  transactionCategories,
  type Scope,
} from '@/features/transaction-review/model'
import { useTwinScope } from '@/features/twin/useTwin'
import { twinScopeKey } from '@/features/twin/model'
import { plannedCashFlowApi } from './api'
import { blankDraft, draftFrom, normalizeDraft, type Draft, type Planned } from './model'
import './planned-cashflows.css'

const errorMessage = (error: unknown) =>
  error instanceof Error ? error.message : '요청을 처리하지 못했습니다.'
const referencedMessage =
  '삭제할 수 없는 항목입니다. 제외 가능한 항목은 분석 제외를 이용해주세요. 사업장 공용 항목은 현재 매장 화면에서 제외할 수 없습니다.'
const excluded404 =
  '현재 매장에서 변경할 수 없는 항목입니다. 사업장 공용 항목이거나 삭제된 항목일 수 있습니다. 목록을 다시 조회하고 담당자에게 문의해 주세요.'
type Action = { kind: 'delete' | 'exclude'; row: Planned }

/* 대시보드(`앞으로 나갈 돈`)에서 여는 자리. 매장 확인은 다른 화면과 같은 훅을 쓴다
   — 여기서 따로 고르게 하면 화면마다 다른 매장을 볼 수 있다 (S15P21A308-485). */
export function PrototypePlannedCashFlows({
  enabled = true,
  ...props
}: {
  enabled?: boolean
  onBack: () => void
  onRebuild?: () => void
  startNew?: boolean
}) {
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
      {scope ? (
        <PlannedCashFlows
          key={twinScopeKey(scope)}
          scope={{
            businessId: scope.businessId,
            storeId: scope.storeId,
            contextKey: scope.userId,
          }}
          {...props}
        />
      ) : (
        !pending &&
        !businesses.error && (
          <p className="tr-notice">
            로그인하고 분석할 가게를 선택하면 예정 수입·지출을 관리할 수 있습니다.
          </p>
        )
      )}
    </>
  )
}

export function PlannedCashFlows({
  scope,
  onBack,
  onRebuild,
  startNew = false,
}: {
  scope: Scope
  onBack: () => void
  /** 저장한 내용은 새 분석을 만들어야 예상에 들어간다. 그 다음 걸음을 화면이 준다. */
  onRebuild?: () => void
  /** 대시보드의 '+ 예정 추가'로 들어오면 등록 창을 바로 연다. */
  startNew?: boolean
}) {
  const [refresh, setRefresh] = useState(0)
  const [editing, setEditing] = useState<Planned | 'new' | null>(startNew ? 'new' : null)
  const [action, setAction] = useState<Action | null>(null)
  const [pending, setPending] = useState(false)
  const busy = useRef(false)
  const active = useRef(true)
  const [notice, setNotice] = useState<string | null>(null)
  /* 원장을 바꾼 뒤에만 분석 갱신을 권한다 — 실패한 요청 뒤에 권하면 없던 변경을
     다시 계산하라는 말이 된다. */
  const [rebuildable, setRebuildable] = useState(false)
  useEffect(() => {
    active.current = true
    return () => {
      active.current = false
    }
  }, [])
  const reload = () => setRefresh((n) => n + 1)
  const list = useQuery({
    queryKey: ['planned-cashflows', scope.contextKey, scope.businessId, scope.storeId, refresh],
    queryFn: ({ signal }) => plannedCashFlowApi.list(scope, signal),
    retry: false,
    staleTime: 0,
  })

  async function confirm() {
    if (!action || busy.current) return
    busy.current = true
    setPending(true)
    setNotice(null)
    try {
      if (action.kind === 'delete') await plannedCashFlowApi.remove(scope, action.row.plannedId)
      else
        await transactionReviewApi.update(
          scope,
          action.row.plannedId,
          action.row.excluded
            ? { excluded: false, applyScope: 'THIS_ONLY' }
            : { excluded: true, excludeReason: 'OTHER', applyScope: 'THIS_ONLY' },
        )
      if (active.current) {
        setAction(null)
        setRebuildable(true)
        setNotice(
          action.kind === 'delete'
            ? '삭제했습니다. 예정 목록을 다시 조회합니다.'
            : '분석 제외 상태를 저장했습니다. 예정 목록을 다시 조회합니다. 변경 사항은 새 분석을 만들고 가정을 확인한 뒤 반영됩니다.',
        )
        reload()
      }
    } catch (error) {
      if (!active.current) return
      reload()
      if (
        error instanceof ApiError &&
        error.status === 409 &&
        action.kind === 'delete' &&
        error.body.code === 'PLANNED_CASHFLOW_REFERENCED'
      )
        setNotice(referencedMessage)
      else if (error instanceof ApiError && error.status === 404 && action.kind === 'exclude')
        setNotice(excluded404)
      else setNotice(`${errorMessage(error)} 목록을 다시 조회해 현재 상태를 확인해 주세요.`)
      setRebuildable(false)
      setAction(null)
    } finally {
      busy.current = false
      if (active.current) setPending(false)
    }
  }
  return (
    <section className="tr pc" aria-label="예정 수입·지출 관리">
      <header className="pc-header">
        <div className="pc-header-copy">
          <h2>예정 수입·지출 관리</h2>
          <p>앞으로 들어오거나 나갈 돈을 저장하고 수정합니다.</p>
        </div>
        <div className="tr-actions">
          <button className="pc-btn" onClick={onBack}>
            ‹ 돌아가기
          </button>
          <button className="pc-btn pc-btn-primary" onClick={() => setEditing('new')}>
            ＋ 예정 추가
          </button>
        </div>
      </header>
      <p className="tr-notice pc-warning">
        저장한 예정은 다음 분석부터 12개월 예상에 반영돼요. 이미 잡힌 비용과 겹치지 않는지 확인해
        주세요.
      </p>
      {notice && (
        <p
          role={notice.includes('삭제할 수') || notice.includes('변경할 수') ? 'alert' : 'status'}
          className="tr-notice"
        >
          {notice}{' '}
          {rebuildable && onRebuild && (
            <button className="pc-btn pc-btn-sm" onClick={onRebuild}>
              새 분석 확인하기
            </button>
          )}
        </p>
      )}
      {list.isFetching && (
        <p role="status" className="tr-notice">
          예정 항목을 불러오는 중입니다.
        </p>
      )}
      {list.error && (
        <p role="alert" className="tr-notice">
          {errorMessage(list.error)} <button onClick={reload}>다시 시도</button>
        </p>
      )}
      {list.data && (
        <div className="pc-list" aria-label="예정 목록">
          {list.data.length === 0 ? (
            <p className="tr-notice">등록된 예정 수입·지출이 없습니다.</p>
          ) : (
            list.data.map((row) => (
              <article className="pc-row" key={row.plannedId}>
                <div>
                  <strong>{row.description || categoryLabels[row.category]}</strong>
                  <p>
                    {row.plannedAt} ·{' '}
                    {row.recurrence ? `매월 ${row.recurrence.dayOfMonth}일` : '한 번'} ·{' '}
                    {categoryLabels[row.category]}
                  </p>
                </div>
                <div className={row.direction === 'IN' ? 'tr-in' : 'tr-out'}>
                  {row.direction === 'IN' ? '+' : '-'}
                  {row.amount.toLocaleString('ko-KR')}원
                </div>
                <div>{row.excluded && <em className="pc-flag">분석 제외</em>}</div>
                <div className="pc-row-actions">
                  <button className="pc-btn pc-btn-sm" onClick={() => setEditing(row)}>
                    수정
                  </button>
                  <button
                    className="pc-btn pc-btn-sm"
                    onClick={() => setAction({ kind: 'exclude', row })}
                  >
                    {row.excluded ? '제외 복원' : '분석 제외'}
                  </button>
                  <button
                    className="pc-btn pc-btn-sm"
                    onClick={() => setAction({ kind: 'delete', row })}
                  >
                    삭제
                  </button>
                </div>
              </article>
            ))
          )}
        </div>
      )}
      {editing && (
        <EditDialog
          row={editing === 'new' ? null : editing}
          scope={scope}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null)
            setRebuildable(true)
            setNotice(
              '저장했습니다. 예정 목록을 다시 조회합니다. 새 분석을 만들고 가정을 확인해 주세요. 저장은 분석 완료를 뜻하지 않습니다.',
            )
            reload()
          }}
          onReadback={reload}
        />
      )}
      <Dialog.Root
        open={!!action}
        onOpenChange={(open) => {
          if (!open && !busy.current) setAction(null)
        }}
      >
        <Dialog.Portal>
          <Dialog.Overlay className="tr-overlay prototype-dialog-overlay" />
          <Dialog.Content
            role="alertdialog"
            className="tr-dialog pc-dialog prototype-dialog-content"
            aria-describedby="pc-confirm-description"
            onEscapeKeyDown={(e) => {
              if (busy.current) e.preventDefault()
            }}
            onPointerDownOutside={(e) => {
              if (busy.current) e.preventDefault()
            }}
          >
            <header className="tr-dialog-header">
              <Dialog.Title>
                {action?.kind === 'delete'
                  ? '예정 항목 삭제'
                  : action?.row.excluded
                    ? '분석 제외 복원'
                    : '분석 제외'}
              </Dialog.Title>
            </header>
            <div className="tr-dialog-body" id="pc-confirm-description">
              {action?.kind === 'delete'
                ? '선택한 예정 항목을 삭제할까요? 과거 분석에서 참조하는 항목은 삭제할 수 없습니다.'
                : '선택한 예정 항목의 분석 제외 상태를 이번 항목에만 변경할까요?'}
            </div>
            <footer className="tr-dialog-actions">
              <button disabled={pending} onClick={() => setAction(null)}>
                취소
              </button>
              <button className="tr-primary" disabled={pending} onClick={() => void confirm()}>
                {action?.kind === 'delete'
                  ? '삭제 확인'
                  : action?.row.excluded
                    ? '복원 확인'
                    : '제외 확인'}
              </button>
            </footer>
          </Dialog.Content>
        </Dialog.Portal>
      </Dialog.Root>
    </section>
  )
}

function EditDialog({
  row,
  scope,
  onClose,
  onSaved,
  onReadback,
}: {
  row: Planned | null
  scope: Scope
  onClose: () => void
  onSaved: () => void
  onReadback: () => void
}) {
  const [draft, setDraft] = useState<Draft>(() => (row ? draftFrom(row) : blankDraft()))
  const [notice, setNotice] = useState<string | null>(null)
  const [pending, setPending] = useState(false)
  const busy = useRef(false)
  const active = useRef(true)
  const retry = useRef<{ fingerprint: string; key: string } | null>(null)
  useEffect(() => {
    active.current = true
    return () => {
      active.current = false
    }
  }, [])
  const change = <K extends keyof Draft>(key: K, value: Draft[K]) =>
    setDraft((current) => ({ ...current, [key]: value }))
  async function save() {
    if (busy.current) return
    let input
    try {
      input = normalizeDraft(draft)
    } catch (error) {
      setNotice(errorMessage(error))
      return
    }
    const fingerprint = JSON.stringify(input)
    const key = retry.current?.fingerprint === fingerprint ? retry.current.key : crypto.randomUUID()
    if (!row) retry.current = { fingerprint, key }
    busy.current = true
    setPending(true)
    setNotice(null)
    try {
      if (row) await plannedCashFlowApi.update(scope, row.plannedId, input)
      else await plannedCashFlowApi.create(scope, input, key)
      if (active.current) onSaved()
    } catch (error) {
      if (!active.current) return
      onReadback()
      setNotice(
        error instanceof ApiError &&
          error.status === 409 &&
          error.body.code === 'IDEMPOTENCY_KEY_REUSED'
          ? '등록 요청 키가 다른 내용에 사용되었습니다. 입력을 변경하거나 담당자에게 문의해 주세요.'
          : `${errorMessage(error)} 자동 재시도하지 않았습니다. 목록을 다시 조회해 저장 상태를 확인한 뒤 같은 입력으로 다시 저장할 수 있습니다.`,
      )
    } finally {
      busy.current = false
      if (active.current) setPending(false)
    }
  }
  return (
    <Dialog.Root
      open
      onOpenChange={(open) => {
        if (!open && !busy.current) onClose()
      }}
    >
      <Dialog.Portal>
        <Dialog.Overlay className="tr-overlay prototype-dialog-overlay" />
        <Dialog.Content
          className="tr-dialog pc-dialog prototype-dialog-content"
          aria-describedby="pc-edit-help"
          onEscapeKeyDown={(e) => {
            if (busy.current) e.preventDefault()
          }}
          onPointerDownOutside={(e) => {
            if (busy.current) e.preventDefault()
          }}
        >
          <header className="tr-dialog-header">
            <Dialog.Title>{row ? '예정 수입·지출 수정' : '예정 수입·지출 등록'}</Dialog.Title>
            <button type="button" aria-label="닫기" disabled={pending} onClick={onClose}>
              ✕
            </button>
          </header>
          <div className="tr-dialog-body">
            <p id="pc-edit-help" className="tr-help">
              입력한 항목은 원장에 저장됩니다. 새 분석을 만들고 가정을 확인해야 예상 계산에
              반영되며, 과거 분석 결과는 유지됩니다.
            </p>
            <div className="pc-fields">
              <label>
                방향
                <select
                  value={draft.direction}
                  onChange={(e) => change('direction', e.target.value as Draft['direction'])}
                >
                  <option value="OUT">나가는 돈</option>
                  <option value="IN">들어오는 돈</option>
                </select>
              </label>
              <label>
                금액 (원)
                <input
                  type="number"
                  min="0"
                  step="1"
                  value={draft.amount}
                  onChange={(e) => change('amount', e.target.value)}
                />
              </label>
              <label>
                예정일
                <input
                  type="date"
                  value={draft.plannedAt}
                  onChange={(e) => change('plannedAt', e.target.value)}
                />
              </label>
              <label>
                분류
                <select
                  value={draft.category}
                  onChange={(e) => change('category', e.target.value as Draft['category'])}
                >
                  {transactionCategories.map((category) => (
                    <option key={category} value={category}>
                      {categoryLabels[category]}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <label>
              설명 (최대 255자)
              <input
                maxLength={255}
                value={draft.description}
                onChange={(e) => change('description', e.target.value)}
              />
            </label>
            <div className="pc-fields">
              <label>
                반복
                <select
                  value={draft.recurrenceType}
                  onChange={(e) =>
                    change('recurrenceType', e.target.value as Draft['recurrenceType'])
                  }
                >
                  <option value="SINGLE">한 번</option>
                  <option value="MONTHLY">매월</option>
                </select>
              </label>
              {draft.recurrenceType === 'MONTHLY' && (
                <>
                  <label>
                    매월 며칠
                    <input
                      type="number"
                      min="1"
                      max="31"
                      step="1"
                      value={draft.dayOfMonth}
                      onChange={(e) => change('dayOfMonth', e.target.value)}
                    />
                  </label>
                  <label>
                    반복 시작일
                    <input
                      type="date"
                      value={draft.effectiveFrom}
                      onChange={(e) => change('effectiveFrom', e.target.value)}
                    />
                  </label>
                  <label>
                    반복 종료일 (선택)
                    <input
                      type="date"
                      value={draft.effectiveTo}
                      onChange={(e) => change('effectiveTo', e.target.value)}
                    />
                  </label>
                </>
              )}
            </div>
            {notice && <p role="alert">{notice}</p>}
          </div>
          <footer className="tr-dialog-actions">
            <button disabled={pending} onClick={onClose}>
              취소
            </button>
            <button className="tr-primary" disabled={pending} onClick={() => void save()}>
              저장
            </button>
          </footer>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
