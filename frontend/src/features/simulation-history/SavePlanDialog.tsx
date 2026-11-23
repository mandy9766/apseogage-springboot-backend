import { useEffect, useRef, useState } from 'react'
import { PlanDialog } from './PlanDialog'
import { saveBlockReason } from './model'
import type { SavePlan, SaveReceipt, SaveTarget } from './model'

export function SavePlanDialog(props: {
  open: boolean
  onClose: () => void
  target: SaveTarget
  save?: SavePlan
  onSaved?: (receipt: SaveReceipt) => void
}) {
  // Recreate state if a different result/store/version is supplied; old requests cannot notify a new context.
  return <SaveForm key={JSON.stringify([props.open, props.target])} {...props} />
}
function SaveForm({
  open,
  onClose,
  target,
  save,
  onSaved,
}: {
  open: boolean
  onClose: () => void
  target: SaveTarget
  save?: SavePlan
  onSaved?: (receipt: SaveReceipt) => void
}) {
  const [name, setName] = useState('')
  const [pending, setPending] = useState(false)
  const [error, setError] = useState(false)
  const [saved, setSaved] = useState(false)
  const locked = useRef(false)
  const alive = useRef(true)
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])
  const clean = name.trim()
  const valid = [...clean].length > 0 && [...clean].length <= 40
  const reason = saveBlockReason(target, !!save)
  async function submit() {
    if (!save || reason || !valid || locked.current || saved) return
    locked.current = true
    setPending(true)
    setError(false)
    try {
      const receipt = await save({
        businessId: target.businessId,
        storeId: target.storeId,
        scenarioId: target.scenarioId,
        resultId: target.resultId,
        ifMatch: target.ifMatch,
        name: clean,
      })
      if (!alive.current) return
      if (
        receipt.scenarioId !== target.scenarioId ||
        receipt.resultId !== target.resultId ||
        receipt.status !== 'SAVED'
      )
        throw new Error('Mismatched save')
      setSaved(true)
      onSaved?.(receipt)
    } catch {
      if (alive.current) setError(true)
    } finally {
      locked.current = false
      if (alive.current) setPending(false)
    }
  }
  return (
    <PlanDialog
      open={open}
      onClose={onClose}
      title="시나리오 저장"
      busy={pending}
      description="지금의 카드 배치와 계산 결과를 함께 보관해요."
    >
      <form
        className="sh-save-form"
        onSubmit={(e) => {
          e.preventDefault()
          void submit()
        }}
      >
        <div className="sh-input-heading">
          <label htmlFor="save-plan-name">계획 이름</label>
          <small id="save-name-help">{[...clean].length}/40자</small>
        </div>
        <input
          id="save-plan-name"
          value={name}
          disabled={pending || saved}
          aria-describedby="save-name-help"
          aria-invalid={[...clean].length > 40 || undefined}
          placeholder="예: 가을 채용과 장비 교체"
          onChange={(e) => setName(e.target.value)}
        />
        <div className="sh-save-note">
          <span className="sh-note-icon" aria-hidden="true">
            ✓
          </span>
          <span>목표 계획으로 적용하려면 저장 후 히스토리에서 선택해 주세요.</span>
        </div>
        {reason && (
          <p className="sh-save-unavailable" role="note">
            {reason}
          </p>
        )}
        {error && (
          <p role="alert">
            저장하지 못했어요. 입력은 그대로 두었어요. 계획 변경 여부와 연결 상태를 확인한 뒤 다시
            시도해 주세요.
          </p>
        )}
        {saved && <p role="status">계획을 저장했어요. 시뮬레이션 히스토리에서 확인할 수 있어요.</p>}
        <div className="sh-dialog-actions">
          <button type="button" className="sh-btn" onClick={onClose} disabled={pending}>
            {saved ? '닫기' : '취소'}
          </button>
          <button
            type="submit"
            className="sh-btn sh-primary"
            disabled={!valid || !!reason || pending || saved}
          >
            {pending ? '저장 중…' : '계획 저장'}
          </button>
        </div>
      </form>
    </PlanDialog>
  )
}
