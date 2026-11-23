import { useId, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { ApiError, apiFetchResponse } from '@/shared/api'
import type { ReadScope } from '@/features/diagnostic-summary/api'
import { PlanDialog } from '../simulation-history/PlanDialog'
import { LATEST_SAVED_RESULT_KEY } from '../simulation-history/public-history-api'

const savedSchema = z.object({
  scenarioId: z.string(),
  name: z.string(),
  status: z.literal('SAVED'),
  scenarioVersion: z.number().int().positive(),
  snapshotId: z.string().regex(/^snp_[0-9A-HJKMNP-TV-Z]{26}$/),
  resultId: z.string(),
  savedAt: z.iso.datetime({ offset: true }),
})

/** The parent keys this form by user, business, store and result to discard stale UI state. */
export function ResultSaveAction({
  scope,
  scenarioId,
  resultId,
  scenarioVersion,
}: {
  scope: ReadScope
  scenarioId: string
  resultId: string
  scenarioVersion: number
}) {
  const [open, setOpen] = useState(false)
  const [name, setName] = useState('')
  const inputId = useId()
  const client = useQueryClient()
  const save = useMutation({
    retry: false,
    // 결과 분석의 기본값이 방금 저장한 계획으로 바뀐다 (Spec 2026-09-25-result-analysis-latest-saved F-1).
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: [LATEST_SAVED_RESULT_KEY] })
    },
    mutationFn: async () => {
      const response = await apiFetchResponse<unknown>(
        `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/scenarios/${encodeURIComponent(scenarioId)}/save`,
        {
          method: 'POST',
          headers: { 'If-Match': `"${scenarioVersion}"` },
          body: JSON.stringify({ name: name.trim(), resultId }),
        },
      )
      const data = savedSchema.parse(response.data)
      if (
        data.scenarioId !== scenarioId ||
        data.resultId !== resultId ||
        data.scenarioVersion !== scenarioVersion ||
        response.headers.get('ETag') !== `"${scenarioVersion}"`
      )
        throw new Error('Invalid saved result')
      return data
    },
  })
  const close = () => {
    setOpen(false)
    if (!save.isSuccess) save.reset()
  }
  return (
    <div>
      {save.isSuccess ? (
        <div role="status">
          <p>계획을 저장했어요.</p>
          <a className="rc-action rc-primary" href="/scenarios/saved#saved">
            저장한 계획 보기
          </a>
        </div>
      ) : (
        <button className="rc-action rc-primary" type="button" onClick={() => setOpen(true)}>
          이 계획 저장
        </button>
      )}
      <PlanDialog
        open={open}
        onClose={close}
        title="이 계획 저장"
        description="계산 당시의 입력과 결과를 저장해요. 목표 선택은 저장한 계획에서 할 수 있어요."
        busy={save.isPending}
      >
        {save.isSuccess ? (
          <div className="sh-save-form">
            <p>시뮬레이션 히스토리에서 확인할 수 있어요.</p>
            <div className="sh-dialog-actions">
              <button type="button" className="sh-btn" onClick={close}>
                닫기
              </button>
              <a className="sh-btn sh-primary" href="/scenarios/saved#saved">
                저장한 계획 보기
              </a>
            </div>
          </div>
        ) : (
          <form
            className="sh-save-form"
            onSubmit={(event) => {
              event.preventDefault()
              if (name.trim() && name.trim().length <= 40 && !save.isPending) save.mutate()
            }}
          >
            <div className="sh-input-heading">
              <label htmlFor={inputId}>계획 이름</label>
              <small id={`${inputId}-help`}>{[...name.trim()].length}/40자</small>
            </div>
            <input
              id={inputId}
              value={name}
              maxLength={40}
              aria-describedby={`${inputId}-help`}
              placeholder="예: 가을 채용과 장비 교체"
              onChange={(event) => setName(event.target.value)}
              disabled={save.isPending}
            />
            {save.isError && (
              <p role="alert">
                {save.error instanceof ApiError && save.error.status === 409
                  ? '계획이 변경됐어요. 다시 계산한 결과에서 저장해 주세요.'
                  : '저장 결과를 확인하지 못했어요. 저장한 계획을 확인한 뒤 다시 시도해 주세요.'}
              </p>
            )}
            <div className="sh-dialog-actions">
              <button type="button" className="sh-btn" disabled={save.isPending} onClick={close}>
                취소
              </button>
              <button
                type="submit"
                className="sh-btn sh-primary"
                disabled={
                  !name.trim() ||
                  save.isPending ||
                  (save.error instanceof ApiError && save.error.status === 409)
                }
              >
                {save.isPending ? '저장 중…' : '저장 확인'}
              </button>
            </div>
          </form>
        )}
      </PlanDialog>
    </div>
  )
}
