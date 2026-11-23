import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { PlanDialog } from './PlanDialog'
import {
  validateHistory,
  type HistoryLoader,
  type HistoryPlan,
  type HistorySnapshot,
} from './model'
import {
  confirmManagementChange,
  ManagementCancelled,
  ManagementPreflightError,
  isRejectedManagementRequest,
  managementError,
  managementReason,
  type ChangeReceipt,
  type EditorTarget,
  type ManagementAction,
  type ManagementConnection,
} from './management'

const labels: Record<ManagementAction, string> = {
  rename: '이름 변경',
  copy: '복제하기',
  edit: '배치 편집',
  delete: '삭제하기',
}
interface Props {
  plan: HistoryPlan
  snapshot: HistorySnapshot
  connection?: ManagementConnection
  load: HistoryLoader
  onUpdated: (snapshot: HistorySnapshot, message: string) => void
}

export function PlanManagement({
  plan: originalPlan,
  snapshot: originalSnapshot,
  connection,
  load,
  onUpdated,
}: Props) {
  // Recover inside the modal so a failed read cannot erase the entered name or old list.
  const [refreshed, setRefreshed] = useState<HistorySnapshot>()
  const snapshot = refreshed ?? originalSnapshot
  const plan = snapshot.plans.find((p) => p.scenarioId === originalPlan.scenarioId) ?? originalPlan
  const [open, setOpen] = useState(false)
  const [action, setAction] = useState<ManagementAction | null>(null)
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [uncertain, setUncertain] = useState(false)
  const [receipt, setReceipt] = useState<ChangeReceipt>()
  const [editor, setEditor] = useState<EditorTarget>()
  const controller = useRef<AbortController | null>(null)
  const locked = useRef(false)
  const nameInput = useRef<HTMLInputElement | null>(null)
  const backButton = useRef<HTMLButtonElement | null>(null)
  const basis = JSON.stringify([originalPlan.scenarioVersion, originalPlan.status])
  const seenBasis = useRef(basis)
  const appliedBasis = useRef<string>()
  const nameId = useId()
  const binding = useMemo(() => {
    if (snapshot.isSample) return undefined
    try {
      return connection?.bind(plan)
    } catch {
      return undefined
    }
  }, [snapshot.isSample, connection, plan])
  useEffect(() => () => controller.current?.abort(), [])
  useEffect(() => {
    if (seenBasis.current === basis) return
    seenBasis.current = basis
    if (appliedBasis.current === basis) {
      appliedBasis.current = undefined
      return
    }
    if (!locked.current && !receipt && !editor && !error && (!open || !action)) {
      setRefreshed(undefined)
      return
    }
    // An external source update invalidates pending input; our own verified refresh does not.
    const wasPending = locked.current || !!receipt || !!editor
    controller.current?.abort()
    locked.current = false
    setBusy(false)
    setReceipt(undefined)
    setEditor(undefined)
    setRefreshed(undefined)
    setUncertain(uncertain || wasPending)
    setError('계획 상태가 변경됐어요. 목록에서 최신 계획을 먼저 확인해 주세요.')
  }, [basis, open, action, receipt, editor, error, uncertain])
  useEffect(() => {
    if (open && action) (nameInput.current ?? backButton.current)?.focus()
  }, [open, action])
  const clean = name.trim()
  const validName = [...clean].length > 0 && [...clean].length <= 40
  const reason = action
    ? managementReason(action, plan, snapshot.isSample, snapshot, connection?.userId, binding)
    : ''
  const needsName =
    action === 'rename' || action === 'copy' || (action === 'edit' && plan.status !== 'DRAFT')
  const submitLabel =
    action === 'rename'
      ? '이름 저장'
      : action === 'delete'
        ? '계획 삭제'
        : action === 'copy'
          ? '복제본 만들기'
          : plan.status === 'DRAFT'
            ? '초안 열기'
            : '복제해서 편집'

  function choose(next: ManagementAction) {
    setAction(next)
    setName(next === 'rename' ? plan.name : `${[...plan.name].slice(0, 36).join('')} 복사본`)
  }
  function apply(next: HistorySnapshot, message: string) {
    const updated = next.plans.find((p) => p.scenarioId === originalPlan.scenarioId)
    if (updated) appliedBasis.current = JSON.stringify([updated.scenarioVersion, updated.status])
    onUpdated(next, message)
  }
  function close() {
    if (locked.current) return
    setOpen(false)
    // Preserve an accepted/uncertain operation across dismissal; reopening must not resend it.
    if (!error && !receipt && !editor) setAction(null)
    if (refreshed) apply(refreshed, '최신 계획 목록을 확인했어요.')
  }
  const target = (p: Pick<HistoryPlan, 'scenarioId' | 'scenarioVersion'>): EditorTarget => ({
    businessId: snapshot.businessId,
    storeId: snapshot.storeId,
    userId: connection!.userId,
    scenarioId: p.scenarioId,
    scenarioVersion: p.scenarioVersion,
  })

  async function openDraft(next: EditorTarget, signal: AbortSignal) {
    setEditor(next)
    try {
      await binding!.openEditor!(next, signal)
      if (!signal.aborted) {
        setOpen(false)
        setAction(null)
        setEditor(undefined)
        setReceipt(undefined)
      }
    } catch {
      if (!signal.aborted)
        setError('초안을 열지 못했어요. 이미 준비된 초안으로 다시 연결할 수 있어요.')
    }
  }
  async function readback(accepted: ChangeReceipt, signal: AbortSignal) {
    try {
      const next = await load({
        businessId: snapshot.businessId,
        storeId: snapshot.storeId,
        signal,
      })
      if (signal.aborted) return
      const copied =
        accepted.action === 'copy' && binding?.readCopy
          ? await binding.readCopy(accepted.value, signal)
          : undefined
      if (signal.aborted) return
      const confirmed = confirmManagementChange(next, snapshot, plan, accepted, copied)
      if (accepted.action === 'copy') {
        setRefreshed(undefined)
        apply(next, '복제본을 작성 중인 초안으로 만들었어요. 원래 계획과 저장 결과는 그대로예요.')
        await openDraft(target(confirmed!), signal)
      } else {
        setOpen(false)
        setAction(null)
        setReceipt(undefined)
        setRefreshed(undefined)
        apply(next, accepted.action === 'rename' ? '계획 이름을 변경했어요.' : '계획을 삭제했어요.')
      }
    } catch {
      if (!signal.aborted)
        setError(
          '요청은 처리됐지만 목록에서 결과를 확인하지 못했어요. 변경 요청을 반복하지 않고 결과만 다시 확인할 수 있어요.',
        )
    }
  }
  async function refresh() {
    if (locked.current) return
    locked.current = true
    setBusy(true)
    const abort = new AbortController()
    controller.current = abort
    try {
      const next = await load({
        businessId: snapshot.businessId,
        storeId: snapshot.storeId,
        signal: abort.signal,
      })
      if (abort.signal.aborted) return
      validateHistory(next, snapshot)
      if (next.isSample) throw new Error('Sample refresh')
      if (!next.plans.some((p) => p.scenarioId === plan.scenarioId)) {
        setOpen(false)
        apply(next, '이 계획이 목록에 없어 최신 목록으로 이동했어요.')
      } else {
        setRefreshed(next)
        setError(
          uncertain
            ? '목록을 불러왔어요. 처리 여부가 불확실해 같은 요청은 다시 보내지 않아요. 목록에서 변경 내용을 확인해 주세요.'
            : '',
        )
      }
    } catch {
      if (!abort.signal.aborted)
        setError(
          '목록을 불러오지 못했어요. 입력과 이전 계획은 그대로 두었어요. 다시 불러와 주세요.',
        )
    } finally {
      locked.current = false
      if (!abort.signal.aborted) setBusy(false)
    }
  }

  async function run(mode: 'submit' | 'read' | 'editor') {
    if (
      locked.current ||
      !binding ||
      reason ||
      (mode === 'submit' &&
        (error || uncertain || receipt || editor || !action || (needsName && !validName)))
    )
      return
    locked.current = true
    setBusy(true)
    setError('')
    const abort = new AbortController()
    controller.current = abort
    try {
      if (mode === 'editor' && editor) await openDraft(editor, abort.signal)
      else if (mode === 'read' && receipt) await readback(receipt, abort.signal)
      else if (action === 'edit' && plan.status === 'DRAFT')
        await openDraft(target(plan), abort.signal)
      else {
        let accepted: ChangeReceipt
        if (action === 'rename')
          accepted = {
            action: 'rename',
            name: clean,
            value: await binding.rename!({
              name: clean,
              ifMatch: binding.ifMatch!,
              signal: abort.signal,
            }),
          }
        else if (action === 'delete') {
          await binding.remove!(abort.signal)
          accepted = { action: 'delete' }
        } else
          accepted = {
            action: 'copy',
            name: clean,
            value: await binding.copy!({ name: clean, useLatestTwin: false, signal: abort.signal }),
          }
        if (abort.signal.aborted) return
        setReceipt(accepted)
        await readback(accepted, abort.signal)
      }
    } catch (failure) {
      if (failure instanceof ManagementCancelled) return
      if (failure instanceof ManagementPreflightError) {
        setError(failure.message)
        return
      }
      if (!abort.signal.aborted) {
        setUncertain(!isRejectedManagementRequest(failure))
        setError(managementError(failure))
      }
    } finally {
      locked.current = false
      if (!abort.signal.aborted) setBusy(false)
    }
  }
  return (
    <>
      <button
        className="sh-btn sh-manage-trigger"
        aria-label="계획 관리"
        title="계획 관리"
        aria-haspopup="dialog"
        onClick={() => setOpen(true)}
      >
        <span aria-hidden="true">···</span>
      </button>
      <PlanDialog
        open={open}
        onClose={close}
        title={action ? labels[action] : '계획 관리'}
        description={plan.name}
        busy={busy}
      >
        {!action ? (
          <div className="sh-management-options">
            {(Object.keys(labels) as ManagementAction[]).map((kind) => (
              <button
                key={kind}
                className={`sh-btn ${kind === 'delete' ? 'sh-danger' : ''}`}
                onClick={() => choose(kind)}
              >
                {labels[kind]}
                <span aria-hidden="true">›</span>
              </button>
            ))}
          </div>
        ) : (
          <form
            className="sh-save-form"
            onSubmit={(e) => {
              e.preventDefault()
              void run('submit')
            }}
          >
            {!receipt && !editor && !error && (
              <button
                ref={backButton}
                type="button"
                className="sh-management-back"
                disabled={busy}
                onClick={() => setAction(null)}
              >
                ‹ 관리 메뉴로
              </button>
            )}
            {needsName && (
              <>
                <div className="sh-input-heading">
                  <label htmlFor={nameId}>계획 이름</label>
                  <small id={`${nameId}-help`}>{[...clean].length}/40자</small>
                </div>
                <input
                  ref={nameInput}
                  id={nameId}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  disabled={busy || !!receipt || !!editor}
                  aria-describedby={`${nameId}-help`}
                  aria-invalid={[...clean].length > 40 || undefined}
                />
              </>
            )}
            <p>
              {action === 'delete'
                ? '이 계획을 목록에서 삭제할까요? 삭제 전에 선택한 계획을 다시 확인해 주세요.'
                : action === 'rename'
                  ? '작성 중인 초안의 이름을 바꿔요. 카드와 배치는 그대로 유지해요.'
                  : plan.status === 'DRAFT'
                    ? '작성하던 초안을 이어서 편집해요.'
                    : '원래 계획은 그대로 두고 새 초안에서 편집해요. 복제본은 다시 계산하기 전이며 저장한 결과와 목표 계획은 바뀌지 않아요.'}
            </p>
            {reason && (
              <p role="note" className="sh-save-unavailable">
                {reason}
              </p>
            )}
            {error && <p role="alert">{error}</p>}
            <div className="sh-dialog-actions">
              <button type="button" className="sh-btn" disabled={busy} onClick={close}>
                취소
              </button>
              {error && !receipt && !editor && (
                <button
                  type="button"
                  className="sh-btn"
                  disabled={busy}
                  onClick={() => void refresh()}
                >
                  계획 목록 새로 불러오기
                </button>
              )}
              {uncertain && refreshed && (
                <button type="button" className="sh-btn" disabled={busy} onClick={close}>
                  목록에서 확인하기
                </button>
              )}
              {editor ? (
                <button
                  type="button"
                  className="sh-btn sh-primary"
                  disabled={busy || !!reason}
                  onClick={() => void run('editor')}
                >
                  초안 다시 열기
                </button>
              ) : receipt ? (
                <button
                  type="button"
                  className="sh-btn sh-primary"
                  disabled={busy || !!reason}
                  onClick={() => void run('read')}
                >
                  {busy ? '확인 중…' : '결과 다시 확인'}
                </button>
              ) : (
                <button
                  type="submit"
                  className={`sh-btn ${action === 'delete' ? 'sh-danger' : 'sh-primary'}`}
                  disabled={busy || !!reason || !!error || (needsName && !validName)}
                >
                  {busy ? '확인 중…' : submitLabel}
                </button>
              )}
            </div>
          </form>
        )}
      </PlanDialog>
    </>
  )
}
