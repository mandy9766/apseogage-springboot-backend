import { useState } from 'react'
import { PlanDialog } from '@/features/simulation-history/PlanDialog'
import { validDraftName } from './scenarioDraftStore'
import './draft.css'

export function PreviewDraftDialog({
  mode,
  name,
  onClose,
  onRename,
  onNew,
  onConfirmNew,
  onResume,
}: {
  mode: 'manage' | 'new' | 'unavailable' | null
  name: string
  onClose: () => void
  onRename: (name: string) => boolean
  onNew: () => void
  onConfirmNew: () => void
  onResume?: () => void
}) {
  return (
    <PlanDialog
      open={mode !== null}
      onClose={onClose}
      title={
        mode === 'unavailable'
          ? '계획을 불러올 수 없어요'
          : mode === 'new'
            ? '아직 저장하지 않았어요'
            : '현재 초안'
      }
      description={
        mode === 'unavailable'
          ? '대시보드의 예시 계획은 실제 저장한 초안으로 불러올 수 없어요. 지금 편집 중인 내용은 그대로 유지됩니다.'
          : mode === 'new'
            ? '새 초안을 만들면 지금 편집 중인 카드·배치·잠금이 사라져요. 저장한 결과와 목표 계획은 유지돼요.'
            : '화면 확인용 예시 초안이에요. 지금 편집 내용은 이 창에서만 보관되며 새로고침하거나 닫으면 사라져요.'
      }
    >
      {mode === 'unavailable' ? (
        <div className="draft-actions">
          {onResume && <button onClick={onResume}>현재 초안 계속 편집</button>}
          <button onClick={onClose}>확인</button>
        </div>
      ) : mode === 'new' ? (
        <div className="draft-actions">
          <button onClick={onClose}>계속 편집하기</button>
          <button onClick={onConfirmNew}>편집 내용 버리고 새로 만들기</button>
        </div>
      ) : mode === 'manage' ? (
        <NameForm name={name} onRename={onRename} onClose={onClose} onNew={onNew} />
      ) : null}
    </PlanDialog>
  )
}

function NameForm({
  name,
  onRename,
  onClose,
  onNew,
}: {
  name: string
  onRename: (name: string) => boolean
  onClose: () => void
  onNew: () => void
}) {
  const [value, setValue] = useState(name)
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault()
        if (onRename(value)) onClose()
      }}
    >
      <label className="draft-name">
        초안 이름
        <input value={value} onChange={(event) => setValue(event.target.value)} maxLength={40} />
      </label>
      {!validDraftName(value) && (
        <p role="alert">초안 이름은 공백을 제외해 1~40자로 입력해주세요.</p>
      )}
      <p className="draft-note">
        아직 서버 초안 저장에 연결되지 않았어요. 배치 메모와 이름 변경은 서버에 저장되지 않습니다.
      </p>
      <div className="draft-actions">
        <button type="button" onClick={onNew}>
          새 초안 만들기
        </button>
        <button type="button" disabled>
          서버에 임시 저장
        </button>
        <button type="submit" disabled={!validDraftName(value)}>
          이름 변경
        </button>
      </div>
    </form>
  )
}
