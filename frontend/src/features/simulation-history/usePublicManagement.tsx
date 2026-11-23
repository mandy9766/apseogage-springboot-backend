import { useCallback, useEffect, useMemo, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import type { DraftScope } from '@/features/scenario-draft/scenarioDraftStore'
import type { EditorScenario } from '@/features/scenario-draft/scenarioEditorApi'
import { createPublicManagement } from './public-management-api'
import { PlanDialog } from './PlanDialog'

export function usePublicManagement(scope: DraftScope | undefined, onEdit: () => void) {
  const client = useQueryClient()
  const [pending, setPending] = useState<{ name: string; finish: (yes: boolean) => void }>()
  const confirmation = useMemo<{ cancel?: () => void }>(() => ({}), [])
  const identity = JSON.stringify(scope)
  useEffect(() => () => confirmation.cancel?.(), [identity, confirmation])
  const confirm = useCallback(
    (draft: EditorScenario, signal: AbortSignal) =>
      new Promise<boolean>((resolve) => {
        confirmation.cancel?.()
        if (signal.aborted) {
          resolve(false)
          return
        }
        const finish = (yes: boolean) => {
          signal.removeEventListener('abort', abort)
          if (confirmation.cancel === abort) confirmation.cancel = undefined
          setPending(undefined)
          resolve(yes && !signal.aborted)
        }
        const abort = () => finish(false)
        confirmation.cancel = abort
        signal.addEventListener('abort', abort, { once: true })
        setPending({ name: draft.name, finish })
      }),
    [confirmation],
  )
  const management = useMemo(
    () =>
      scope
        ? createPublicManagement(scope, confirm, (draft) => {
            client.setQueryData(
              ['scenario-draft', scope.userId, scope.businessId, scope.storeId],
              draft,
            )
            onEdit()
          })
        : undefined,
    [scope, confirm, client, onEdit],
  )
  const replacementDialog = (
    <PlanDialog
      open={!!pending}
      title="작성 중인 초안을 교체할까요?"
      description="기존 초안을 삭제한 뒤 저장 계획의 복제본을 만듭니다. 원래 저장 계획과 결과는 유지됩니다."
      onClose={() => pending?.finish(false)}
    >
      <p>
        작성 중인 ‘{pending?.name}’의 편집 내용은 삭제돼요. 복제에 실패하면 다시 시도하기 전에
        초안을 확인해 주세요.
      </p>
      <div className="sh-dialog-actions">
        <button className="sh-btn" onClick={() => pending?.finish(false)}>
          기존 초안 유지
        </button>
        <button className="sh-btn sh-primary" onClick={() => pending?.finish(true)}>
          초안 삭제 후 복제
        </button>
      </div>
    </PlanDialog>
  )
  return { management, replacementDialog }
}
