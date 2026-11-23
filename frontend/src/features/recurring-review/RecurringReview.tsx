import { useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { ApiError } from '@/shared/api/client'
import {
  categories,
  categoryLabels,
  modifiedDecision,
  validScope,
  reviewReasonLabels,
  statusLabels,
} from './model'
import type { Candidate, CandidatePage, Decision, ReviewBinding, SaveResult, Status } from './model'
import './review.css'
import { failureMessage } from './failure'
import { transactionReviewApi } from '@/features/transaction-review/api'
import { ClassifyDialog } from '@/features/transaction-review/ClassifyDialog'
import type { Transaction } from '@/features/transaction-review/model'

function aiSuggestionLabel(candidate: Candidate): string {
  if (
    candidate.status !== 'DETECTED' ||
    candidate.confirmedCategory != null ||
    candidate.classificationSource !== 'AI_INTERPRETED'
  )
    return ''
  const confidence = candidate.categoryConfidence
  const score =
    typeof confidence === 'number' &&
    Number.isFinite(confidence) &&
    confidence >= 0 &&
    confidence <= 1
      ? ` · 분류 신뢰도 ${Math.round(confidence * 100)}%`
      : ''
  return `AI 제안${score} · 사용자 확인 필요 · `
}

export function RecurringReview({
  binding,
  onBack,
  onDash,
}: {
  binding?: ReviewBinding
  onBack?: () => void
  onDash?: () => void
}) {
  return (
    <section className="rr" aria-label="반복 후보 확인">
      <header className="rr-header">
        <div>
          <h2>분류한 거래 확인하기</h2>
          <p>탐지 결과를 확인하고 반복 후보를 직접 확정해 주세요.</p>
        </div>
        <div className="rr-actions">
          <button onClick={onBack}>‹ 뒤로가기</button>
          <button onClick={onDash}>대시보드로 가기 ›</button>
        </div>
      </header>
      {binding && validScope(binding.scope) ? (
        <Connected key={JSON.stringify(binding.scope)} binding={binding} />
      ) : (
        <div role="status" className="rr-notice">
          선택한 가게와 매장 연결이 준비되면 반복 후보를 확인할 수 있습니다. 아직 실제 후보를
          조회하거나 저장하지 않았습니다.
        </div>
      )}
    </section>
  )
}
function Connected({ binding: { scope, api } }: { binding: ReviewBinding }) {
  const [data, setData] = useState<CandidatePage | null>(null)
  const [page, setPage] = useState(0)
  const [status, setStatus] = useState<Status | ''>('DETECTED')
  const [selected, setSelected] = useState<string[]>([])
  const [editing, setEditing] = useState<Candidate | null>(null)
  const [evidenceEditing, setEvidenceEditing] = useState<Transaction | null>(null)
  const [evidenceLoading, setEvidenceLoading] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [attempt, setAttempt] = useState(0)
  const active = useRef(true)
  const pending = useRef(false)
  const saved = useRef(false)
  const bulkAttempt = useRef<{ signature: string; key: string } | null>(null)
  const evidencePending = useRef(false)
  const evidenceRequest = useRef(0)
  const evidenceAbort = useRef<AbortController | null>(null)
  useEffect(() => {
    active.current = true
    return () => {
      active.current = false
      evidenceRequest.current += 1
      evidencePending.current = false
      evidenceAbort.current?.abort()
    }
  }, [])
  useEffect(() => {
    const abort = new AbortController()
    let current = true
    api
      .list(scope, page, status, abort.signal)
      .then((result) => {
        if (current) {
          setData(result)
          saved.current = false
          if (page > 0 && page >= result.page.totalPages)
            setPage(Math.max(0, result.page.totalPages - 1))
        }
      })
      .catch((err) => {
        if (current)
          setError(
            `${saved.current ? '저장은 완료됐지만 목록을 다시 불러오지 못했습니다. ' : ''}${failureMessage(err)}`,
          )
      })
      .finally(() => {
        if (current) setLoading(false)
      })
    return () => {
      current = false
      abort.abort()
    }
  }, [api, scope, page, status, attempt])
  function resetList() {
    setLoading(true)
    setData(null)
    setError('')
    setSelected([])
  }
  async function save(operation: () => Promise<SaveResult>, success: (r: SaveResult) => string) {
    if (pending.current) return
    pending.current = true
    setBusy(true)
    setError('')
    try {
      const result = await operation()
      if (!active.current) return
      saved.current = true
      setNotice(
        success(result) +
          (result.twinRebuildRequired ? ' 분석 기준선 반영은 아직 완료되지 않았습니다.' : ''),
      )
      setEditing(null)
      bulkAttempt.current = null
      resetList()
      setAttempt((a) => a + 1)
    } catch (err) {
      if (!active.current) return
      setError(failureMessage(err))
      if (err instanceof ApiError && err.status === 409) {
        setEditing(null)
        setNotice(failureMessage(err))
        resetList()
        setAttempt((a) => a + 1)
      }
    } finally {
      pending.current = false
      if (active.current) setBusy(false)
    }
  }
  function bulk(target: 'CONFIRMED' | 'EXCLUDED') {
    const ids = [...selected].sort()
    if (!ids.length || ids.length > 100) return
    if (
      target === 'CONFIRMED' &&
      data?.content.some(
        (candidate) =>
          ids.includes(candidate.candidateId) && candidate.reviewReason === 'EVIDENCE_CHANGED',
      )
    ) {
      setNotice('근거가 변경된 후보는 개별 근거를 다시 확인한 뒤 처리해 주세요.')
      return
    }
    const signature = JSON.stringify([ids, target])
    if (bulkAttempt.current?.signature !== signature)
      bulkAttempt.current = { signature, key: crypto.randomUUID() }
    const key = bulkAttempt.current.key
    void save(
      () =>
        api.bulk(scope, ids, target, key).then((r) => {
          return {
            ...r,
            message: `${r.confirmedCount}건 처리, ${r.failedCount}건 실패.${r.failures.map((f) => ` ${f.candidateId}: ${f.reason}`).join('')}`,
          }
        }),
      (r) => (r as SaveResult & { message: string }).message,
    )
  }
  function editEvidence(eventId: string) {
    if (evidencePending.current) return
    evidencePending.current = true
    const request = ++evidenceRequest.current
    const abort = new AbortController()
    evidenceAbort.current?.abort()
    evidenceAbort.current = abort
    setEditing(null)
    setEvidenceEditing(null)
    setEvidenceLoading(eventId)
    setError('')
    void transactionReviewApi
      .exact(scope, eventId, abort.signal)
      .then((transaction) => {
        if (active.current && request === evidenceRequest.current)
          setEvidenceEditing(transaction)
      })
      .catch((err) => {
        if (active.current && request === evidenceRequest.current && !abort.signal.aborted)
          setError(failureMessage(err))
      })
      .finally(() => {
        if (request === evidenceRequest.current) {
          evidencePending.current = false
          if (active.current) setEvidenceLoading(null)
        }
      })
  }
  function editCandidate(candidate: Candidate) {
    if (evidencePending.current || evidenceEditing) return
    setEditing(candidate)
  }
  function refreshAfterTransactionSave(message: string) {
    setEditing(null)
    setEvidenceEditing(null)
    setNotice(message)
    saved.current = true
    resetList()
    setAttempt((value) => value + 1)
  }
  async function reconcileUncertainTransaction(eventId: string) {
    setEvidenceEditing(null)
    setNotice(
      '저장 응답을 확인하지 못해 자동 재전송하지 않았습니다. 거래 상태와 후보 목록을 다시 확인합니다.',
    )
    resetList()
    setAttempt((value) => value + 1)
    try {
      await transactionReviewApi.exact(scope, eventId)
      if (active.current)
        setNotice(
          '저장 응답은 불확실하지만 실제 거래 상태를 다시 확인했습니다. 후보 목록을 확인해 주세요.',
        )
    } catch (err) {
      if (active.current)
        setError(`저장 응답 이후 실제 거래를 다시 확인하지 못했습니다. ${failureMessage(err)}`)
    }
  }
  const selectedHasEvidenceChanged =
    data?.content.some(
      (candidate) =>
        selected.includes(candidate.candidateId) && candidate.reviewReason === 'EVIDENCE_CHANGED',
    ) ?? false
  return (
    <>
      <p className="rr-notice">
        후보 제외는 반복 후보에서 제외하는 처리입니다. 일회성 확정이나 과거 거래 삭제가 아닙니다.
      </p>
      <div className="rr-actions">
        <label>
          후보 상태{' '}
          <select
            aria-label="후보 상태"
            value={status}
            disabled={busy}
            onChange={(e) => {
              resetList()
              setPage(0)
              setStatus(e.target.value as Status | '')
            }}
          >
            <option value="">전체</option>
            <option value="DETECTED">확인 필요</option>
            <option value="CONFIRMED">확정</option>
            <option value="MODIFIED">수정됨</option>
            <option value="EXCLUDED">제외됨</option>
          </select>
        </label>
        <button
          disabled={busy || loading}
          onClick={() => {
            setEditing(null)
            resetList()
            setAttempt((a) => a + 1)
          }}
        >
          목록 새로고침
        </button>
      </div>
      {notice && <p role="status">{notice}</p>}
      {!editing && error && <p role="alert">{error}</p>}
      {loading && <p role="status">후보를 불러오는 중입니다.</p>}
      {data && (
        <>
          <div className="rr-actions">
            <span>{selected.length}건 선택</span>
            <button
              disabled={busy || !selected.length || selectedHasEvidenceChanged}
              onClick={() => bulk('CONFIRMED')}
            >
              선택 후보 확인
            </button>
            <button disabled={busy || !selected.length} onClick={() => bulk('EXCLUDED')}>
              선택 후보 제외
            </button>
          </div>
          {!data.content.length && <p>현재 조건에 해당하는 후보가 없습니다.</p>}
          {data.content.map((candidate) => (
            <article className="rr-row" key={candidate.candidateId}>
              <div className="rr-actions">
                <input
                  type="checkbox"
                  aria-label={`${candidate.label ?? candidate.counterparty ?? candidate.candidateId} 선택`}
                  disabled={busy || candidate.status !== 'DETECTED'}
                  checked={selected.includes(candidate.candidateId)}
                  onChange={(e) =>
                    setSelected((old) =>
                      e.target.checked
                        ? [...old, candidate.candidateId]
                        : old.filter((id) => id !== candidate.candidateId),
                    )
                  }
                />
                <strong>{candidate.label ?? candidate.counterparty ?? '거래처 정보 없음'}</strong>
                <span>
                  {categoryLabels[candidate.confirmedCategory ?? candidate.suggestedCategory]}
                </span>
                <span>{statusLabels[candidate.status]}</span>
                <b>
                  {(candidate.confirmedAmount ?? candidate.averageAmount).toLocaleString('ko-KR')}원
                </b>
                <button
                  disabled={
                    busy ||
                    evidenceLoading != null ||
                    evidenceEditing != null ||
                    candidate.status !== 'DETECTED'
                  }
                  onClick={() => editCandidate(candidate)}
                >
                  확인·수정
                </button>
              </div>
              {candidate.needsReview && (
                <p>
                  검토 필요:{' '}
                  {reviewReasonLabels[candidate.reviewReason ?? ''] ?? '근거를 확인해 주세요.'}
                </p>
              )}
              <p>
                {aiSuggestionLabel(candidate)}
                {candidate.categoryReason ?? '분류 근거가 제공되지 않았습니다.'} {candidate.note}
              </p>
              <details>
                <summary>반복 {candidate.occurrenceCount}회 · 탐지 근거 보기</summary>
                <p>
                  탐지 분류: {categoryLabels[candidate.suggestedCategory]} · 평균{' '}
                  {candidate.averageAmount.toLocaleString('ko-KR')}원
                </p>
                {candidate.evidenceTransactions.map((t) => (
                  <p key={t.transactionId}>
                    {t.occurredAt} · {t.amount.toLocaleString('ko-KR')}원{' '}
                    <button
                      type="button"
                      disabled={busy || evidenceLoading != null}
                      aria-label={`근거 거래 수정 ${t.occurredAt} ${t.amount.toLocaleString('ko-KR')}원`}
                      onClick={() => editEvidence(t.transactionId)}
                    >
                      {evidenceLoading === t.transactionId ? '거래 확인 중' : '근거 거래 수정'}
                    </button>
                  </p>
                ))}
                {!candidate.evidenceTransactions.length && (
                  <p>수정할 수 있는 근거 거래가 없습니다.</p>
                )}
              </details>
            </article>
          ))}
          <nav className="rr-actions" aria-label="후보 페이지">
            <button
              disabled={busy || page === 0}
              onClick={() => {
                resetList()
                setPage((p) => p - 1)
              }}
            >
              이전
            </button>
            <span>
              {page + 1} / {Math.max(1, data.page.totalPages)}
            </span>
            <button
              disabled={busy || page + 1 >= data.page.totalPages}
              onClick={() => {
                resetList()
                setPage((p) => p + 1)
              }}
            >
              다음
            </button>
          </nav>
        </>
      )}
      {editing && (
        <CandidateDialog
          key={editing.candidateId}
          candidate={editing}
          busy={busy}
          error={error}
          onClose={() => setEditing(null)}
          onSave={(decision) =>
            void save(
              () => api.decide(scope, editing.candidateId, decision),
              () => '후보 결정을 저장했습니다.',
            )
          }
          onEditEvidence={editEvidence}
        />
      )}
      {evidenceEditing && (
        <ClassifyDialog
          key={`${scope.contextKey}:${scope.businessId}:${scope.storeId}:${evidenceEditing.eventId}`}
          scope={scope}
          row={evidenceEditing}
          onClose={() => setEvidenceEditing(null)}
          onUncertain={reconcileUncertainTransaction}
          onSaved={refreshAfterTransactionSave}
        />
      )}
    </>
  )
}
function CandidateDialog({
  candidate,
  busy,
  error,
  onClose,
  onSave,
  onEditEvidence,
}: {
  candidate: Candidate
  busy: boolean
  error: string
  onClose: () => void
  onSave: (d: Decision) => void
  onEditEvidence: (eventId: string) => void
}) {
  const opener = useRef(
    document.activeElement instanceof HTMLElement ? document.activeElement : null,
  )
  const [category, setCategory] = useState(
    candidate.confirmedCategory ?? candidate.suggestedCategory,
  )
  const [amount, setAmount] = useState(String(candidate.confirmedAmount ?? candidate.averageAmount))
  const [label, setLabel] = useState(candidate.label ?? '')
  const [invalid, setInvalid] = useState('')
  return (
    <Dialog.Root
      open
      onOpenChange={(open) => {
        if (!open && !busy) onClose()
      }}
    >
      <Dialog.Portal>
        <Dialog.Overlay className="rr-overlay" />
        <Dialog.Content
          className="rr-dialog"
          onCloseAutoFocus={(e) => {
            if (opener.current?.isConnected) {
              e.preventDefault()
              opener.current.focus()
            }
          }}
          onEscapeKeyDown={(e) => {
            if (busy) e.preventDefault()
          }}
          onPointerDownOutside={(e) => {
            if (busy) e.preventDefault()
          }}
        >
          <Dialog.Title>거래 내역을 확인하고 분류해주세요</Dialog.Title>
          <Dialog.Description>
            탐지값은 제안입니다. 이 반복 후보의 확인·수정·제외를 직접 선택해 주세요.
          </Dialog.Description>
          <Dialog.Close disabled={busy} aria-label="닫기" className="rr-close">
            ×
          </Dialog.Close>
          <p>{candidate.counterparty ?? '거래처 정보 없음'}</p>
          {candidate.evidenceTransactions.length ? (
            <div>
              <p>근거 거래</p>
              {candidate.evidenceTransactions.map((transaction) => (
                <button
                  type="button"
                  key={transaction.transactionId}
                  disabled={busy}
                  aria-label={`근거 거래 수정 ${transaction.occurredAt} ${transaction.amount.toLocaleString('ko-KR')}원`}
                  onClick={() => onEditEvidence(transaction.transactionId)}
                >
                  근거 거래 수정 · {transaction.occurredAt} ·{' '}
                  {transaction.amount.toLocaleString('ko-KR')}원
                </button>
              ))}
            </div>
          ) : (
            <p>수정할 수 있는 근거 거래가 없습니다.</p>
          )}
          <form
            onSubmit={(e) => {
              e.preventDefault()
              try {
                setInvalid('')
                onSave(modifiedDecision(category, amount, label))
              } catch (err) {
                setInvalid((err as Error).message)
              }
            }}
          >
            <fieldset disabled={busy}>
              <label>
                분류
                <select
                  value={category}
                  onChange={(e) => setCategory(e.target.value as typeof category)}
                >
                  {categories.map((c) => (
                    <option key={c} value={c}>
                      {categoryLabels[c]}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                확정 금액(원)
                <input
                  inputMode="numeric"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                />
              </label>
              <label>
                직접 입력 명칭
                <input maxLength={100} value={label} onChange={(e) => setLabel(e.target.value)} />
              </label>
              {invalid && <p role="alert">{invalid}</p>}
              {error && <p role="alert">{error}</p>}
              <div className="rr-actions">
                <button type="button" onClick={() => onSave({ status: 'CONFIRMED' })}>
                  탐지 내용 그대로 확인
                </button>
                <button type="submit">수정 내용 저장</button>
                <button type="button" onClick={() => onSave({ status: 'EXCLUDED' })}>
                  반복 후보에서 제외
                </button>
              </div>
            </fieldset>
          </form>
          <p>반복 후보 결정과 근거 거래 수정은 서로 별도로 저장됩니다.</p>
          {busy && <p role="status">저장 중입니다.</p>}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
